// One-off machine translation of catalogue descriptions into Spanish.
// Source: src/lib/openGym/details/desc-en.js (copied from frontend/src/exercise-desc/en.js)
// Output: src/lib/openGym/details/desc-es.js
// The output is cached: re-running only translates ids that are missing.
import { readFile, writeFile } from 'node:fs/promises'
import { dirname, join, resolve } from 'node:path'
import { fileURLToPath, pathToFileURL } from 'node:url'

const here = dirname(fileURLToPath(import.meta.url))
const root = resolve(here, '..')
const enPath = join(root, 'src', 'lib', 'openGym', 'details', 'desc-en.js')
const esPath = join(root, 'src', 'lib', 'openGym', 'details', 'desc-es.js')
const SEP = ' ||| '
const MAX = 1600

const en = (await import(pathToFileURL(enPath).href)).default
let es = {}
try {
  es = (await import(pathToFileURL(esPath).href)).default
} catch { /* first run */ }

const missing = Object.entries(en).filter(([id]) => !es[id])
if (!missing.length) {
  console.log('desc-es.js is already complete')
  process.exit(0)
}
console.log(`Translating ${missing.length} descriptions (${Object.keys(es).length} cached)…`)

const sleep = ms => new Promise(resolve => setTimeout(resolve, ms))

async function translate (text) {
  const url = 'https://translate.googleapis.com/translate_a/single?client=gtx&sl=en&tl=es&dt=t&q=' + encodeURIComponent(text)
  let last
  for (let attempt = 0; attempt < 4; attempt++) {
    try {
      const response = await fetch(url)
      if (!response.ok) throw new Error(`HTTP ${response.status}`)
      const data = await response.json()
      return data[0].map(part => part[0]).join('')
    } catch (error) {
      last = error
      await sleep(800 * (attempt + 1))
    }
  }
  throw last
}

async function translateOne (text) {
  for (let attempt = 0; attempt < 3; attempt++) {
    const out = (await translate(text)).trim()
    if (out) return out
    await sleep(500)
  }
  return text
}

let done = 0
for (let i = 0; i < missing.length;) {
  const batch = []
  let size = 0
  while (i < missing.length && (batch.length === 0 || size + missing[i][1].length + SEP.length <= MAX)) {
    batch.push(missing[i++])
    size += batch[batch.length - 1][1].length + SEP.length
  }
  const joined = batch.map(([, text]) => text).join(SEP)
  let parts = []
  try {
    parts = (await translate(joined)).split(SEP)
  } catch { /* fall through to one by one */ }
  if (parts.length !== batch.length) {
    for (const [id, text] of batch) es[id] = await translateOne(text)
  } else {
    batch.forEach(([id], index) => { es[id] = parts[index].trim() })
  }
  done += batch.length
  if (done % 200 < batch.length) {
    console.log(`  ${done}/${missing.length}`)
    await writeFile(esPath, header() + 'export default ' + JSON.stringify(es) + '\n', 'utf8')
  }
  await sleep(120)
}

function header () {
  return '// machine-translated from exercise-desc/en.js by scripts/translate-descriptions.mjs\n' +
    '// generated file: do not edit by hand\n'
}

await writeFile(esPath, header() + 'export default ' + JSON.stringify(es) + '\n', 'utf8')
console.log(`Wrote ${Object.keys(es).length} Spanish descriptions to ${esPath}`)
