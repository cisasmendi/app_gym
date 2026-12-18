// Bootstrap del catálogo openGym: descarga/caché por versión, hidrata el catálogo
// legado (openGym/exercises.js) y aplica los packs de idioma.
import { writable, get } from 'svelte/store'
import { loadCatalogData, getLangData } from './cache.js'
import { hydrateCatalogue } from '../openGym/exercises.js'
import { applyLangFromData } from '../openGym/i18n.js'

export const catalogState = writable({
  loading: false,
  ready: false,
  offline: false,
  version: null,
  total: 0,
  loaded: 0,
  error: '',
})

let loadPromise = null

export function ensureCatalog ({ force = false } = {}) {
  const current = get(catalogState)
  if (current.ready && !force) return Promise.resolve(current)
  if (loadPromise && !force) return loadPromise

  catalogState.update(s => ({ ...s, loading: true, error: '', loaded: 0 }))
  loadPromise = (async () => {
    try {
      const record = await loadCatalogData({
        force,
        onProgress: (loaded, total) => catalogState.update(s => ({ ...s, loaded, total })),
      })
      hydrateCatalogue(record.rows, record.aliases)
      const lang = (typeof localStorage !== 'undefined' && localStorage.getItem('nuevo_pagina.lang')) || 'es'
      const data = await getLangData(lang)
      await applyLangFromData(lang, data)
      const next = {
        loading: false,
        ready: true,
        offline: !!record.offline,
        version: record.version || null,
        total: record.rows.length,
        loaded: record.rows.length,
        error: '',
      }
      catalogState.set(next)
      return next
    } catch (error) {
      const next = {
        loading: false,
        ready: false,
        offline: false,
        version: null,
        total: 0,
        loaded: 0,
        error: error?.message || 'No se pudo cargar el catálogo.',
      }
      catalogState.set(next)
      throw error
    } finally {
      loadPromise = null
    }
  })()
  return loadPromise
}
