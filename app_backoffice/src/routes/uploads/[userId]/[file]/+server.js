import { readFile } from 'node:fs/promises'
import { resolve } from 'node:path'
import { error } from '@sveltejs/kit'
import { requireUser } from '#lib/server/auth.js'
import { UPLOAD_DIR, isStoredPath } from '#lib/server/uploads.js'

const MIME = {
  '.jpg': 'image/jpeg',
  '.jpeg': 'image/jpeg',
  '.png': 'image/png',
  '.webp': 'image/webp',
}

export async function GET (event) {
  const user = requireUser(event)
  const { userId, file } = event.params
  if (!/^\d+$/.test(userId)) throw error(404, 'No encontrado')
  const relative = `${userId}/${file}`
  if (!isStoredPath(relative)) throw error(404, 'No encontrado')
  if (user.role === 'socio' && Number(userId) !== user.id) throw error(403, 'Sin permiso')

  try {
    const buffer = await readFile(resolve(UPLOAD_DIR, relative))
    const extension = relative.slice(relative.lastIndexOf('.')).toLowerCase()
    return new Response(buffer, {
      headers: {
        'content-type': MIME[extension] || 'application/octet-stream',
        'cache-control': 'private, max-age=3600',
      },
    })
  } catch {
    throw error(404, 'No encontrado')
  }
}
