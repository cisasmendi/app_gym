// Exercise media server.
//
// Real media is optional and licensed separately from the catalogue. If a folder with the
// `still/` and `clip/` subfolders is available (MEDIA_DIR, static/exercise-media or the
// upstream ../catalogue/media), it is streamed as-is. Otherwise the API answers with a
// local placeholder so the UI never shows broken images or floods the console with 404s.
import { createReadStream, readFileSync } from 'node:fs'
import { stat } from 'node:fs/promises'
import { extname, resolve } from 'node:path'
import { Readable } from 'node:stream'

// Tiny .env reader so MEDIA_DIR also works in plain Node and during dev without
// depending on framework-specific env modules.
function readDotEnv () {
  const values = {}
  for (const file of ['.env.local', '.env']) {
    try {
      for (const line of readFileSync(file, 'utf8').split(/\r?\n/)) {
        const match = line.match(/^\s*([A-Za-z_][A-Za-z0-9_]*)\s*=\s*(.*)\s*$/)
        if (!match) continue
        let value = match[2].trim()
        if ((value.startsWith('"') && value.endsWith('"')) || (value.startsWith("'") && value.endsWith("'"))) {
          value = value.slice(1, -1)
        }
        values[match[1]] = value
      }
    } catch {
      // No env file: fine.
    }
  }
  return values
}

const DOTENV = readDotEnv()

// Real media is optional and licensed separately from the catalogue. Look for it in
// MEDIA_DIR (.env or process environment) and in the usual local layouts.
const mediaRoots = () => [
  process.env.MEDIA_DIR,
  DOTENV.MEDIA_DIR,
  resolve('static/exercise-media'),
  resolve('..', 'catalogue', 'media'),
]
  .filter(Boolean)
  .map(root => resolve(root))

const TYPES = {
  '.webp': 'image/webp',
  '.jpg': 'image/jpeg',
  '.jpeg': 'image/jpeg',
  '.png': 'image/png',
  '.gif': 'image/gif',
  '.mp4': 'video/mp4',
  '.webm': 'video/webm',
}

const STILL_TYPES = /\.(webp|jpe?g|png|gif)$/i
const CLIP_TYPES = /\.(mp4|webm)$/i

export async function serveMedia (relativePath) {
  const clean = String(relativePath || '').replaceAll('\\', '/').replace(/^\/+/, '')
  if (!clean || clean.includes('..')) return null

  for (const root of mediaRoots()) {
    const file = resolve(root, clean)
    if (!file.startsWith(root)) continue
    try {
      const info = await stat(file)
      if (!info.isFile()) continue
      const stream = Readable.toWeb(createReadStream(file))
      return new Response(stream, {
        headers: {
          'content-type': TYPES[extname(file).toLowerCase()] || 'application/octet-stream',
          'content-length': String(info.size),
          'cache-control': 'public, max-age=3600',
        },
      })
    } catch {
      // Try the next root.
    }
  }
  return null
}

const PLACEHOLDER = `<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 360 360" role="img" aria-label="Sin imagen">
  <rect width="360" height="360" fill="#1c1c1e"/>
  <rect x="70" y="164" width="28" height="32" rx="6" fill="#3a3a3c"/>
  <rect x="104" y="149" width="28" height="62" rx="6" fill="#48484a"/>
  <rect x="132" y="171" width="96" height="18" rx="9" fill="#3a3a3c"/>
  <rect x="228" y="149" width="28" height="62" rx="6" fill="#48484a"/>
  <rect x="262" y="164" width="28" height="32" rx="6" fill="#3a3a3c"/>
  <text x="180" y="248" text-anchor="middle" fill="#8e8e93" font-family="Segoe UI, system-ui, sans-serif" font-size="16">Sin imagen</text>
</svg>`

export function placeholderStill () {
  return new Response(PLACEHOLDER, {
    headers: {
      'content-type': 'image/svg+xml; charset=utf-8',
      'cache-control': 'public, max-age=3600',
    },
  })
}

export function emptyClip () {
  return new Response(null, { status: 204, headers: { 'cache-control': 'public, max-age=3600' } })
}

export const isStillPath = path => STILL_TYPES.test(String(path || ''))
export const isClipPath = path => CLIP_TYPES.test(String(path || ''))
