import { DatabaseSync } from 'node:sqlite'
import { existsSync } from 'node:fs'
import { resolve } from 'node:path'
import { migrate } from './schema.js'

const dbPath = resolve(process.env.DATABASE_PATH || 'data/app.db')

let db = globalThis.__appGymDb || null

/**
 * Lazily open the SQLite database. Lazy on purpose: `vite build` imports this module
 * while bundling the server routes, and it must not fail on a machine that has not
 * seeded the database yet.
 */
export function getDb () {
  if (db) return db
  if (!existsSync(dbPath)) {
    throw new Error(
      `SQLite database not found at ${dbPath}. Run "npm run db:seed" first ` +
      '(or set DATABASE_PATH to point at another file).'
    )
  }
  db = new DatabaseSync(dbPath)
  db.exec('PRAGMA journal_mode = WAL')
  db.exec('PRAGMA foreign_keys = ON')
  migrate(db)
  globalThis.__appGymDb = db
  return db
}

export { dbPath }
