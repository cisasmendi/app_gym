// Read side of the SQLite store. Everything here is server-only: routes call it and
// SvelteKit serialises the plain objects to the client.
import { getDb } from './db.js'

const cache = new Map()

function once (key, fn) {
  if (cache.has(key)) return cache.get(key)
  const value = fn()
  cache.set(key, value)
  return value
}

const parseJson = (text, fallback) => {
  if (text == null) return fallback
  try { return JSON.parse(text) } catch { return fallback }
}

/**
 * The catalogue in the exact shape the existing openGym client modules expect
 * (n, bp, eq, tg, mg, sm, img, gif, cat, primaries...) so the muscle map, search
 * and filter code keep working unchanged while the data lives in SQLite.
 */
export function getCatalogue () {
  return once('catalogue', () => {
    const rows = getDb().prepare(`
      SELECT id, name, body_part, target, equipment, category, mg, sm, img, gif,
             fv, mv, hd, mk, nd, ds, primaries, secondaries
        FROM exercises
       ORDER BY ord, id
    `).all()

    return rows.map(row => ({
      id: row.id,
      n: row.name,
      bp: row.body_part,
      eq: row.equipment,
      tg: row.target,
      mg: row.mg,
      sm: parseJson(row.sm, []),
      img: row.img,
      gif: row.gif,
      cat: row.category,
      ...(row.fv ? { fv: row.fv } : {}),
      ...(row.mv ? { mv: row.mv } : {}),
      ...(row.hd ? { hd: true } : {}),
      ...(row.mk != null ? { mk: row.mk } : {}),
      ...(row.nd != null ? { nd: parseJson(row.nd, []) } : {}),
      ...(row.ds ? { ds: true } : {}),
      ...(row.primaries ? { primaries: parseJson(row.primaries, []) } : {}),
      ...(row.secondaries ? { secondaries: parseJson(row.secondaries, []) } : {}),
    }))
  })
}

export function getAliases () {
  return once('aliases', () => {
    const out = {}
    for (const row of getDb().prepare('SELECT drawing_id, exercise_id FROM exercise_aliases').all()) {
      out[row.drawing_id] = row.exercise_id
    }
    return out
  })
}

/** UI dictionary, translated names and instructions for one language. */
export function getLangPacks (lang) {
  if (lang === 'en') return { lang, dict: {}, instr: {}, names: {} }
  return once(`lang:${lang}`, () => {
    const dict = {}
    for (const row of getDb().prepare('SELECT key, value FROM ui_strings WHERE lang = ?').all(lang)) {
      dict[row.key] = parseJson(row.value, row.value)
    }

    const instr = {}
    const names = {}
    for (const row of getDb().prepare(
      'SELECT exercise_id, name, instructions FROM exercise_i18n WHERE lang = ?'
    ).all(lang)) {
      if (row.name) names[row.exercise_id] = row.name
      if (row.instructions) instr[row.exercise_id] = parseJson(row.instructions, [])
    }

    return { lang, dict, instr, names }
  })
}

/**
 * Detail packs: English instructions/descriptions as the universal fallback, plus the
 * current language's descriptions (instructions for the current language already ride
 * along with getLangPacks).
 */
export function getDetails (lang) {
  return once(`details:${lang}`, () => {
    const enInstr = {}
    const enDesc = {}
    for (const row of getDb().prepare(
      "SELECT exercise_id, description, instructions FROM exercise_i18n WHERE lang = 'en'"
    ).all()) {
      if (row.instructions) enInstr[row.exercise_id] = parseJson(row.instructions, [])
      if (row.description) enDesc[row.exercise_id] = row.description
    }

    const descs = {}
    if (lang !== 'en') {
      for (const row of getDb().prepare(
        'SELECT exercise_id, description FROM exercise_i18n WHERE lang = ? AND description IS NOT NULL'
      ).all(lang)) {
        descs[row.exercise_id] = row.description
      }
    }

    return { enInstr, enDesc, descs }
  })
}

export function getStats () {
  return once('stats', () => {
    const db = getDb()
    return {
      exercises: db.prepare('SELECT COUNT(*) AS n FROM exercises').get().n,
      translations: db.prepare('SELECT COUNT(*) AS n FROM exercise_i18n').get().n,
      uiStrings: db.prepare('SELECT COUNT(*) AS n FROM ui_strings').get().n,
    }
  })
}
