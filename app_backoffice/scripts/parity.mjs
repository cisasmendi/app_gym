// Compares the extracted muscle module with the original frontend implementation.
// Run: node scripts/parity.mjs
import assert from 'node:assert/strict'
import { dirname, resolve } from 'node:path'
import { fileURLToPath, pathToFileURL } from 'node:url'

const here = dirname(fileURLToPath(import.meta.url))
const root = resolve(here, '..')
const load = path => import(pathToFileURL(path).href)

const [origEx, origMus, newEx, newMus] = await Promise.all([
  load(resolve(root, '..', 'frontend/src/lib/exercises.js')),
  load(resolve(root, '..', 'frontend/src/lib/muscles.js')),
  load(resolve(root, 'src/lib/openGym/exercises.js')),
  load(resolve(root, 'src/lib/openGym/muscles.js')),
])

const problems = []
const check = (label, a, b) => {
  try {
    assert.deepEqual(a, b)
  } catch {
    problems.push(label)
  }
}

const catalogue = origEx.EXDB
for (const ex of catalogue) {
  check(`weights ${ex.id}`, origMus.muscleWeightsOf(ex), newMus.muscleWeightsOf(ex))
  check(`muscles ${ex.id}`, origMus.musclesOf(ex), newMus.musclesOf(ex))
  check(`groups ${ex.id}`, origMus.muscleGroupsOf(ex), newMus.muscleGroupsOf(ex))
}

const names = [
  'quads', 'quadriceps', 'lats', 'latissimus dorsi', 'core', 'abdominals',
  'shoulders', 'deltoids', 'rear deltoids', 'rotator cuff', 'upper back',
  'lower back', 'spine', 'traps', 'levator scapulae', 'adductors', 'abductors',
  'cardiovascular system', 'hands', 'ankles', 'wrists', 'grip muscles', 'nope',
]
for (const name of names) check(`canonical ${name}`, origMus.canonicalMuscle(name), newMus.canonicalMuscle(name))

const items = catalogue.filter((_, i) => i % 37 === 0).map((ex, i) => ({ id: ex.id, sets: (i % 5) + 1 }))
check('loadOf', origMus.loadOf(items), newMus.loadOf(items))
check('levelsOf', origMus.levelsOf(origMus.loadOf(items)), newMus.levelsOf(newMus.loadOf(items)))

console.log(`Checked ${catalogue.length} catalogue exercises, ${names.length} aliases, loadOf.`)
if (problems.length) {
  console.error(`Mismatches: ${problems.length}`)
  for (const problem of problems.slice(0, 20)) console.error(' -', problem)
  process.exit(1)
}
console.log('Parity OK: extracted module matches frontend/src/lib.')
