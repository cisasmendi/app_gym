// Catálogo global cacheado en IndexedDB por catalog_version.
// - Pide /catalog/version, y si cambió descarga el catálogo (full en inglés + lite en
//   español) y los packs de idioma es/en + aliases.
// - Offline: si la versión no se puede consultar, usa la última copia cacheada.
import { apiGet } from '../api/client.js'

const DB_NAME = 'opengym-cache'
const DB_VERSION = 1
const STORE = 'kv'
const CATALOG_KEY = 'catalog'
const LANG_PREFIX = 'lang:'

let memory = null // { version, rows, aliases, liteEs }
const langMemory = new Map()
let openingDb = null

const parseArray = value => {
  if (Array.isArray(value)) return value
  if (value == null || value === '') return []
  if (typeof value === 'string') {
    try {
      const parsed = JSON.parse(value)
      return Array.isArray(parsed) ? parsed : [parsed]
    } catch {
      return [value]
    }
  }
  return []
}

function openDb () {
  if (typeof indexedDB === 'undefined') return Promise.resolve(null)
  if (openingDb) return openingDb
  openingDb = new Promise(resolve => {
    try {
      const request = indexedDB.open(DB_NAME, DB_VERSION)
      request.onupgradeneeded = () => {
        const db = request.result
        if (!db.objectStoreNames.contains(STORE)) db.createObjectStore(STORE)
      }
      request.onsuccess = () => resolve(request.result)
      request.onerror = () => resolve(null)
    } catch {
      resolve(null)
    }
  })
  return openingDb
}

async function idbGet (key) {
  const db = await openDb()
  if (!db) return null
  return new Promise(resolve => {
    try {
      const tx = db.transaction(STORE, 'readonly')
      const req = tx.objectStore(STORE).get(key)
      req.onsuccess = () => resolve(req.result ?? null)
      req.onerror = () => resolve(null)
    } catch {
      resolve(null)
    }
  })
}

async function idbSet (key, value) {
  const db = await openDb()
  if (!db) return
  return new Promise(resolve => {
    try {
      const tx = db.transaction(STORE, 'readwrite')
      tx.objectStore(STORE).put(value, key)
      tx.oncomplete = () => resolve()
      tx.onerror = () => resolve()
    } catch {
      resolve()
    }
  })
}

function normalizeRow (row) {
  if (!row || row.id == null) return null
  const out = {
    id: String(row.id),
    n: row.name || row.n || '',
    bp: row.bodyPart || row.bp || '',
    eq: row.equipment || row.eq || '',
    tg: row.target || row.tg || '',
    cat: row.category || row.cat || '',
  }
  if (row.mg != null) out.mg = row.mg
  const sm = parseArray(row.sm)
  if (sm.length) out.sm = sm
  if (row.mk != null) out.mk = row.mk
  const nd = parseArray(row.nd)
  if (nd.length) out.nd = nd
  if (row.ds) out.ds = true
  const primaries = parseArray(row.primaries)
  if (primaries.length) out.primaries = primaries
  const secondaries = parseArray(row.secondaries)
  if (secondaries.length) out.secondaries = secondaries
  return out
}

function normalizeLangData (lang, data) {
  const items = (data?.items || []).map(item => ({
    id: String(item.id),
    name: item.name || '',
    description: item.description || '',
    instructions: Array.isArray(item.instructions)
      ? item.instructions
      : (item.instructions ? [String(item.instructions)] : []),
  }))
  return { lang, dict: data?.dict || {}, items }
}

async function fetchFullRows (onProgress) {
  const rows = []
  for (let page = 0; page < 50; page++) {
    const data = await apiGet(`/catalog/exercises?lang=en&size=500&page=${page}`)
    const items = data?.items || []
    for (const item of items) {
      const row = normalizeRow(item)
      if (row) rows.push(row)
    }
    onProgress?.(rows.length, data?.total || 0)
    if (items.length < 500) break
  }
  return rows
}

async function fetchCatalogFromNetwork (version, onProgress) {
  const [rows, liteEs, langEs, langEn, aliasesRaw] = await Promise.all([
    fetchFullRows(onProgress),
    apiGet('/catalog/exercises?lang=es&lite=true').catch(() => null),
    apiGet('/catalog/lang/es').catch(() => null),
    apiGet('/catalog/lang/en').catch(() => null),
    apiGet('/catalog/aliases'),
  ])
  const aliases = {}
  for (const row of aliasesRaw || []) {
    if (row?.drawingId && row?.exerciseId) aliases[row.drawingId] = row.exerciseId
  }
  const liteEsNames = {}
  for (const item of liteEs?.items || []) {
    if (item?.id && item?.name) liteEsNames[String(item.id)] = item.name
  }
  const record = { version, rows, aliases, liteEs: liteEsNames }
  await idbSet(CATALOG_KEY, record)
  if (langEs) await idbSet(LANG_PREFIX + 'es', { version, data: normalizeLangData('es', langEs) })
  if (langEn) await idbSet(LANG_PREFIX + 'en', { version, data: normalizeLangData('en', langEn) })
  return record
}

/**
 * Garantiza catálogo + aliases + lite es cargados en memoria. Devuelve
 * { version, rows, aliases, liteEs, offline, cached }.
 */
export async function loadCatalogData ({ force = false, onProgress } = {}) {
  let version = null
  let networkError = null
  try {
    const meta = await apiGet('/catalog/version')
    version = meta?.version || null
  } catch (error) {
    networkError = error
  }

  if (memory && version && memory.version === version && !force) {
    return { ...memory, offline: false, cached: true }
  }

  const cached = await idbGet(CATALOG_KEY)
  if (cached && version && cached.version === version && !force) {
    memory = cached
    return { ...cached, offline: false, cached: true }
  }

  if (!version) {
    if (cached) {
      memory = cached
      return { ...cached, offline: true, cached: true, error: networkError }
    }
    throw networkError || new Error('No se pudo cargar el catálogo')
  }

  try {
    const record = await fetchCatalogFromNetwork(version, onProgress)
    memory = record
    return { ...record, offline: false, cached: false }
  } catch (error) {
    if (cached) {
      memory = cached
      return { ...cached, offline: true, cached: true, error }
    }
    throw error
  }
}

export const getLoadedCatalog = () => memory

export function mergeLiteLanguage (lang, data) {
  if (lang !== 'es' || !memory?.liteEs || !data) return data
  const names = data.items.map(item => item.name)
  void names
  data.items = data.items.map(item => {
    if (item.name) return item
    const fallback = memory.liteEs?.[item.id]
    return fallback ? { ...item, name: fallback } : item
  })
  // Si algún ejercicio no vino en el pack, la lite trae su nombre en español.
  const known = new Set(data.items.map(item => item.id))
  for (const [id, name] of Object.entries(memory.liteEs || {})) {
    if (!known.has(id)) data.items.push({ id, name, description: '', instructions: [] })
  }
  return data
}

export async function getLangData (lang) {
  const code = lang === 'es' ? 'es' : 'en'
  if (langMemory.has(code)) return langMemory.get(code)
  const version = memory?.version || null
  const cached = await idbGet(LANG_PREFIX + code)
  if (cached && (!version || cached.version === version)) {
    const data = mergeLiteLanguage(code, cached.data)
    langMemory.set(code, data)
    return data
  }
  try {
    const raw = await apiGet(`/catalog/lang/${encodeURIComponent(code)}`)
    const data = mergeLiteLanguage(code, normalizeLangData(code, raw))
    langMemory.set(code, data)
    if (version) await idbSet(LANG_PREFIX + code, { version, data })
    return data
  } catch (error) {
    if (cached) {
      const data = mergeLiteLanguage(code, cached.data)
      langMemory.set(code, data)
      return data
    }
    throw error
  }
}

export function packsFromLangData (lang, data) {
  if (lang === 'en') return { lang: 'en', dict: {}, instr: null, names: null }
  const dict = data?.dict || {}
  const instr = {}
  const names = {}
  for (const item of data?.items || []) {
    if (item.name) names[item.id] = item.name
    if (item.instructions?.length) instr[item.id] = item.instructions
  }
  return { lang, dict, instr, names }
}

export function detailsFromLangData (lang, enData, curData) {
  const enInstr = {}
  const enDesc = {}
  for (const item of enData?.items || []) {
    if (item.instructions?.length) enInstr[item.id] = item.instructions
    if (item.description) enDesc[item.id] = item.description
  }
  const descs = {}
  if (lang !== 'en') {
    for (const item of curData?.items || []) {
      if (item.description) descs[item.id] = item.description
    }
  }
  return { enInstr, enDesc, descs }
}

export function resetCatalogMemory () {
  memory = null
  langMemory.clear()
}
