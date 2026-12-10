// Seeds data/app.db from the extracted openGym data modules plus the gym demo data.
//
//   npm run db:seed      # rebuild the database from scratch
//   npm run db:reset     # same thing
//   node scripts/seed-db.mjs --if-missing   # used by predev, no-op when the DB exists
//
// Everything is written inside one transaction, so a failed seed leaves no half-built
// database behind.
import { existsSync, mkdirSync, rmSync } from 'node:fs'
import { dirname, resolve } from 'node:path'
import { DatabaseSync } from 'node:sqlite'

import { EXDB, EXALIAS } from '../src/lib/openGym/exercises-data.js'
import MUSCLE_MAP from '../src/lib/openGym/exercise-muscle-map.json' with { type: 'json' }
import descEn from '../src/lib/openGym/details/desc-en.js'
import descEs from '../src/lib/openGym/details/desc-es.js'
import instrEn from '../src/lib/openGym/instr/en.js'
import instrEs from '../src/lib/openGym/instr/es.js'
import namesEs from '../src/lib/openGym/exercise-names/es.js'
import localeEs from '../src/lib/openGym/locales/es.js'
import { SCHEMA } from '../src/lib/server/schema.js'
import { hashPassword } from '../src/lib/server/auth.js'

// Prototype-only strings the Spanish catalogue pack does not carry (mirrors i18n.js).
const EXTRA_ES = {
  'Language': 'Idioma',
  'Body figure': 'Figura corporal',
  'Muscle groups': 'Grupos musculares',
  'All of them': 'Todos',
  'Any of them': 'Cualquiera',
  'Muscle stimulus': 'Estímulo muscular',
  'About': 'Descripción',
  'Svelte extraction · {0} exercises from the openGym catalogue': 'Extracción en Svelte · {0} ejercicios del catálogo de openGym',
  'Prototype only. No backend, no account, no sync. Data and geometry are copied from {0} by {1}.': 'Solo prototipo. Sin backend, sin cuenta, sin sincronización. Los datos y la geometría se copian de {0} con {1}.',
  'Local prototype · SvelteKit + SQLite · {0} exercises': 'Prototipo local · SvelteKit + SQLite · {0} ejercicios',
}

const args = new Set(process.argv.slice(2))
const ifMissing = args.has('--if-missing')
const dbPath = resolve(process.env.DATABASE_PATH || 'data/app.db')

if (ifMissing && existsSync(dbPath)) {
  console.log(`SQLite database already present at ${dbPath}; skipping seed.`)
  process.exit(0)
}

mkdirSync(dirname(dbPath), { recursive: true })
for (const suffix of ['', '-wal', '-shm']) {
  const file = dbPath + suffix
  if (existsSync(file)) rmSync(file)
}

const db = new DatabaseSync(dbPath)
db.exec('PRAGMA journal_mode = WAL')
db.exec('PRAGMA foreign_keys = ON')
db.exec(SCHEMA)

const json = value => (value == null ? null : JSON.stringify(value))
const int = value => (value == null ? null : typeof value === 'boolean' ? (value ? 1 : 0) : Number(value) || 0)
const text = value => (value == null ? null : String(value))
const now = () => new Date().toISOString()
const today = () => now().slice(0, 10)
const addMonths = (iso, months) => {
  const date = new Date(iso + 'T00:00:00Z')
  const day = date.getUTCDate()
  date.setUTCDate(1)
  date.setUTCMonth(date.getUTCMonth() + months)
  const lastDay = new Date(Date.UTC(date.getUTCFullYear(), date.getUTCMonth() + 1, 0)).getUTCDate()
  date.setUTCDate(Math.min(day, lastDay))
  return date.toISOString().slice(0, 10)
}

const insertExercise = db.prepare(`
  INSERT INTO exercises
    (id, ord, name, body_part, target, equipment, category, mg, sm, img, gif,
     fv, mv, hd, mk, nd, ds, primaries, secondaries)
  VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
`)
const insertAlias = db.prepare('INSERT INTO exercise_aliases (drawing_id, exercise_id) VALUES (?, ?)')
const insertI18n = db.prepare(`
  INSERT INTO exercise_i18n (exercise_id, lang, name, description, instructions)
  VALUES (?, ?, ?, ?, ?)
`)
const insertString = db.prepare('INSERT OR REPLACE INTO ui_strings (lang, key, value) VALUES (?, ?, ?)')
const insertMeta = db.prepare('INSERT INTO meta (key, value) VALUES (?, ?)')
const insertSetting = db.prepare('INSERT OR REPLACE INTO settings (key, value) VALUES (?, ?)')
const insertUser = db.prepare(`
  INSERT INTO users
    (username, email, password_hash, role, first_name, last_name, dni, birth_date, phone,
     status, active, consent_at, consent_version, created_at)
  VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 1, ?, ?, ?)
`)
const insertPlan = db.prepare(
  'INSERT INTO plans (name, description, price_cents, active, created_at) VALUES (?, ?, ?, 1, ?)'
)
const insertMembership = db.prepare(
  'INSERT INTO memberships (user_id, plan_id, starts_on, ends_on, status, created_at) VALUES (?, ?, ?, ?, ?, ?)'
)
const insertPayment = db.prepare(`
  INSERT INTO payments
    (user_id, membership_id, plan_id, amount_cents, method, status, created_by, created_at,
     membership_prev_ends, membership_was_created)
  VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
`)
const insertCategory = db.prepare('INSERT INTO expense_categories (name) VALUES (?)')

const DEMO_USERS = [
  {
    username: 'admin', password: 'admin123', role: 'admin',
    email: 'admin@gym.local', first_name: 'Admin', last_name: 'General', dni: '20000001',
    birth_date: '1985-01-15', phone: '11 5000-0001',
  },
  {
    username: 'manager', password: 'manager123', role: 'manager',
    email: 'manager@gym.local', first_name: 'Marta', last_name: 'Recepción', dni: '20000002',
    birth_date: '1990-06-20', phone: '11 5000-0002',
  },
  {
    username: 'usuario', password: 'usuario123', role: 'socio',
    email: 'usuario@gym.local', first_name: 'Lucas', last_name: 'Demo', dni: '30111222',
    birth_date: '1998-03-10', phone: '11 5000-0003',
  },
]

db.exec('BEGIN')
try {
  // --- catalogue -----------------------------------------------------------
  EXDB.forEach((raw, index) => {
    const meta = MUSCLE_MAP[raw.id] || {}
    const ex = { ...raw, ...meta }
    insertExercise.run(
      ex.id, index, text(ex.n), text(ex.bp), text(ex.tg), text(ex.eq), text(ex.cat), text(ex.mg),
      json(Array.isArray(ex.sm) ? ex.sm : ex.sm ? [ex.sm] : []),
      text(ex.img), text(ex.gif), text(ex.fv), text(ex.mv), int(ex.hd) ?? 0, text(ex.mk),
      json(ex.nd), int(ex.ds), json(meta.primaries), json(meta.secondaries),
    )
    insertI18n.run(ex.id, 'en', null, descEn[ex.id] ?? null, json(instrEn[ex.id]))
    insertI18n.run(ex.id, 'es', namesEs[ex.id] ?? null, descEs[ex.id] ?? null, json(instrEs[ex.id]))
  })

  for (const [drawingId, exerciseId] of Object.entries(EXALIAS)) {
    if (EXDB.some(ex => ex.id === exerciseId)) insertAlias.run(drawingId, exerciseId)
  }

  for (const [key, value] of Object.entries(localeEs)) insertString.run('es', key, JSON.stringify(value))
  for (const [key, value] of Object.entries(EXTRA_ES)) insertString.run('es', key, JSON.stringify(value))

  // --- gym settings --------------------------------------------------------
  insertSetting.run('gym_name', 'openGym')
  insertSetting.run('currency', 'ARS')
  insertSetting.run('locale', 'es-AR')
  insertSetting.run('grace_days', '3')
  insertSetting.run('consent_version', 'v1')

  // --- users ---------------------------------------------------------------
  for (const user of DEMO_USERS) {
    insertUser.run(
      user.username, user.email, hashPassword(user.password), user.role,
      user.first_name, user.last_name, user.dni, user.birth_date, user.phone,
      user.role === 'socio' ? 'active' : 'active',
      user.role === 'socio' ? now() : null,
      user.role === 'socio' ? 'v1' : null,
      now(),
    )
  }

  // --- plans ---------------------------------------------------------------
  insertPlan.run('Mensual', 'Acceso libre al gimnasio durante un mes.', 1_500_000, now())
  insertPlan.run('Trimestral', 'Tres meses de acceso con precio promocional.', 4_000_000, now())
  insertPlan.run('Anual', 'Doce meses de acceso al mejor precio.', 14_000_000, now())

  // --- demo membership + payment for the socio test user -------------------
  const socio = db.prepare("SELECT id FROM users WHERE username = 'usuario'").get()
  const admin = db.prepare("SELECT id FROM users WHERE username = 'admin'").get()
  const monthly = db.prepare("SELECT id, price_cents FROM plans WHERE name = 'Mensual'").get()
  if (socio && admin && monthly) {
    const starts = today()
    const ends = addMonths(starts, 1)
    const membership = insertMembership.run(socio.id, monthly.id, starts, ends, 'active', now())
    insertPayment.run(
      socio.id, Number(membership.lastInsertRowid), monthly.id, monthly.price_cents,
      'other', 'approved', admin.id, now(), null, 1,
    )
  }

  // --- expense categories --------------------------------------------------
  for (const name of ['Alquiler', 'Servicios', 'Sueldos', 'Mantenimiento', 'Insumos', 'Impuestos', 'Otros']) {
    insertCategory.run(name)
  }

  insertMeta.run('seeded_at', now())
  insertMeta.run('source', 'src/lib/openGym')
  insertMeta.run('exercises', String(EXDB.length))
  insertMeta.run('demo_users', 'admin/manager/usuario')

  db.exec('COMMIT')
} catch (error) {
  db.exec('ROLLBACK')
  db.close()
  console.error('Seed failed:', error)
  process.exit(1)
}

const count = table => db.prepare(`SELECT COUNT(*) AS n FROM ${table}`).get().n
console.log(`Seeded ${dbPath}`)
console.log(`  exercises   ${count('exercises')}`)
console.log(`  aliases     ${count('exercise_aliases')}`)
console.log(`  i18n rows   ${count('exercise_i18n')}`)
console.log(`  ui strings  ${count('ui_strings')}`)
console.log(`  users       ${count('users')}  (admin/admin123, manager/manager123, usuario/usuario123)`)
console.log(`  plans       ${count('plans')}`)
console.log(`  categories  ${count('expense_categories')}`)
db.close()
