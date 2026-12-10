// Svelte shell around i18n-core.js. Language packs and detail packs now come from the
// SQLite-backed API instead of static imports, so the 5 MB of translations no longer
// ship in the browser bundle.
import { writable } from 'svelte/store'
import {
  LANGS, RTL_LANGS, t, tn, instrFor, descFor, exerciseNameFor, exerciseNameSearchText,
  exerciseNameClass, getLang, getVersion, baseLang, _setLangState, _setDetails,
  _setDetailsLoader, _detailsFailed,
} from './i18n-core.js'

export {
  LANGS, RTL_LANGS, t, tn, instrFor, descFor, exerciseNameFor, exerciseNameSearchText,
  exerciseNameClass, getLang, getVersion, baseLang,
}

const SUPPORTED = new Set(['en', 'es'])

// Bumped only when the language itself changes, so a detail sheet is not remounted when its
// instructions finish loading. The keyed block in +page.svelte listens to this one.
export const langChange = writable(0)
export const detailsVersion = writable(0)

const notifyDetails = () => detailsVersion.update(n => n + 1)

let detailsLoaded = false

const pickLang = next => (SUPPORTED.has(next) ? next : 'en')

async function fetchJson (url) {
  const response = await fetch(url, { headers: { accept: 'application/json' } })
  if (!response.ok) throw new Error(`Request failed (${response.status}): ${url}`)
  return response.json()
}

/** Apply packs that are already in hand (the initial page load comes this way). */
export function applyLang (next, packs = {}) {
  const l = pickLang(next)
  _setLangState(l, packs.dict || {}, packs.instr || null, packs.names || null, false, false)
  if (typeof document !== 'undefined') {
    document.documentElement.lang = l
    document.documentElement.dir = RTL_LANGS.has(l) ? 'rtl' : 'ltr'
  }
  langChange.update(n => n + 1)
  return l
}

/** Switch language: fetch that language's packs from SQLite and remember the choice. */
export async function setLang (next) {
  const l = pickLang(next)
  const packs = await fetchJson(`/api/lang/${encodeURIComponent(l)}`)
  applyLang(l, packs)
  if (typeof document !== 'undefined') {
    document.cookie = `lang=${l}; path=/; max-age=31536000; samesite=lax`
  }
  if (detailsLoaded) await loadDetails()
  return l
}

async function loadDetails () {
  const l = getLang()
  try {
    const data = await fetchJson(`/api/details?lang=${encodeURIComponent(l)}`)
    detailsLoaded = true
    const current = _setDetails(data.enInstr, data.enDesc, data.descs, l)
    notifyDetails()
    if (!current) return loadDetails()
  } catch {
    _detailsFailed()
  }
}

_setDetailsLoader(loadDetails)
