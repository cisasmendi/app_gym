import { createReadStream } from 'node:fs'
import { stat } from 'node:fs/promises'
import { extname, resolve } from 'node:path'
import { defineConfig } from 'vite'
import { svelte } from '@sveltejs/vite-plugin-svelte'

const MEDIA = resolve(import.meta.dirname, '..', 'catalogue', 'media')
const TYPES = { '.webp': 'image/webp', '.mp4': 'video/mp4' }

const media = () => ({
  name: 'catalogue-media',
  configureServer (server) {
    server.middlewares.use('/exercise-media', serveMedia)
  },
  configurePreviewServer (server) {
    server.middlewares.use('/exercise-media', serveMedia)
  },
})

function serveMedia (req, res, next) {
  const path = decodeURIComponent((req.url || '').split('?')[0])
  const file = resolve(MEDIA, '.' + path)
  if (!file.startsWith(MEDIA) || !TYPES[extname(file)]) return next()
  stat(file).then(info => {
    if (!info.isFile()) return next()
    res.setHeader('Content-Type', TYPES[extname(file)])
    res.setHeader('Content-Length', info.size)
    res.setHeader('Cache-Control', 'public, max-age=3600')
    createReadStream(file).pipe(res)
  }).catch(() => next())
}

export default defineConfig({
  plugins: [svelte(), media()],
  build: { target: 'es2022' },
})
