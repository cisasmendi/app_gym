// Svelte shell around i18n-core.js. Los packs de idioma y los detalles salen del
// backend (/catalog/lang/{lang}) y se reutilizan desde la caché IndexedDB del catálogo.
import { writable } from 'svelte/store'
import {
  LANGS, RTL_LANGS, t, tn, instrFor, descFor, exerciseNameFor, exerciseNameSearchText,
  exerciseNameClass, getLang, getVersion, baseLang, _setLangState, _setDetails,
  _setDetailsLoader, _detailsFailed,
} from './i18n-core.js'
import {
  getLangData, packsFromLangData, detailsFromLangData,
} from '../catalog/cache.js'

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

const pickLang = next => (SUPPORTED.has(next) ? next : 'es')

/** Apply packs that are already in hand (dict/instr/names + lang). */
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

/** Apply language from cached/remote packs. */
export async function applyLangFromData (next, data) {
  const l = pickLang(next)
  const packs = packsFromLangData(l, data)
  applyLang(l, packs)
  if (l === 'en') {
    detailsLoaded = false
    _setDetails(null, null, null, l)
  }
  return l
}

/** Switch language: load that language's packs and remember the choice. */
export async function setLang (next) {
  const l = pickLang(next)
  const data = await getLangData(l)
  await applyLangFromData(l, data)
  if (typeof document !== 'undefined') {
    localStorage.setItem('nuevo_pagina.lang', l)
    document.cookie = `lang=${l}; path=/; max-age=31536000; samesite=lax`
  }
  detailsLoaded = false
  if (l !== 'en') await loadDetails()
  return l
}

async function loadDetails () {
  const l = getLang()
  try {
    const enData = await getLangData('en')
    const curData = l === 'en' ? null : await getLangData(l)
    const data = detailsFromLangData(l, enData, curData)
    detailsLoaded = true
    const current = _setDetails(data.enInstr, data.enDesc, data.descs, l)
    notifyDetails()
    if (!current) return loadDetails()
  } catch {
    _detailsFailed()
  }
}

_setDetailsLoader(loadDetails)
