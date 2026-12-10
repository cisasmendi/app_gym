// Copies the muscle-map module out of the main frontend into this SPA.
// Run from anywhere: node scripts/sync-openGym.mjs
// Re-run after the source changes; the one rewrite below is deterministic.
import { copyFile, mkdir, readFile, writeFile } from 'node:fs/promises'
import { dirname, join, resolve } from 'node:path'
import { fileURLToPath } from 'node:url'

const here = dirname(fileURLToPath(import.meta.url))
const root = resolve(here, '..')
const src = resolve(root, '..', 'frontend', 'src', 'lib')
const out = join(root, 'src', 'lib', 'openGym')

const copies = [
  ['body-paths.js', 'body-paths.js'],
  ['body-geometry.js', 'body-geometry.js'],
  ['body-geometry-level.js', 'body-geometry-level.js'],
  ['muscle-filter.js', 'muscle-filter.js'],
  // exercises.js is intentionally NOT copied: this project has a SQLite-backed version
  // with hydrateCatalogue(). Re-apply that change if the upstream module is needed.
  ['i18n-core.js', 'i18n-core.js'],
  ['exercise-aliases.js', 'exercise-aliases.js'],
  ['catalogue-langs.js', 'catalogue-langs.js'],
  ['exercises-data.js', 'exercises-data.js'],
  ['exercise-muscle-map.json', 'exercise-muscle-map.json'],
  ['catalogue-v13-ids.json', 'catalogue-v13-ids.json'],
]

const languageCopies = [
  ['../locales/es.js', 'locales/es.js'],
  ['../exercise-names/es.js', 'exercise-names/es.js'],
  ['../instr/en.js', 'instr/en.js'],
  ['../instr/es.js', 'instr/es.js'],
  ['../exercise-desc/en.js', 'details/desc-en.js'],
]

const MUSCLES_IMPORTS = `import { isWarmupRow } from './workout-model.js'
import { EXIDX, smOf, isBuiltinEx } from './exercises.js'
import { todayISO, weekKey, MONDAY } from './format.js'
import { queueOf } from './queue.js'
import { workoutAt } from './history.js'`

const COMPAT_IMPORTS = `import { isWarmupRow, todayISO, weekKey, MONDAY, queueOf, workoutAt } from './compat.js'
import { EXIDX, smOf, isBuiltinEx } from './exercises.js'`

async function main() {
  for (const [from, to] of copies) {
    await mkdir(dirname(join(out, to)), { recursive: true })
    await copyFile(join(src, from), join(out, to))
  }
  for (const [from, to] of languageCopies) {
    await mkdir(dirname(join(out, to)), { recursive: true })
    await copyFile(join(src, from), join(out, to))
  }

  const muscles = (await readFile(join(src, 'muscles.js'), 'utf8')).replace(/\r\n/g, '\n')
  if (!muscles.includes(MUSCLES_IMPORTS)) {
    throw new Error('muscles.js import block changed; update the sync script')
  }
  await writeFile(join(out, 'muscles.js'), muscles.replace(MUSCLES_IMPORTS, COMPAT_IMPORTS), 'utf8')
  console.log('openGym module synced into', out)
  console.log('Now run "npm run db:seed" to rebuild data/app.db from the synced data.')
}

main().catch(error => {
  console.error(error.message || error)
  process.exit(1)
})
