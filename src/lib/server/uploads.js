// Local image storage for profile and face photos.
import { mkdir, unlink, writeFile } from 'node:fs/promises'
import { randomUUID } from 'node:crypto'
import { resolve } from 'node:path'

export const UPLOAD_DIR = resolve(process.env.UPLOAD_DIR || 'data/uploads')

const IMAGE_TYPES = {
  'image/jpeg': '.jpg',
  'image/png': '.png',
  'image/webp': '.webp',
}
const MAX_BYTES = 5 * 1024 * 1024

export function isStoredPath (value) {
  return typeof value === 'string' && /^\d+\/[a-z0-9-]+\.(jpg|png|webp)$/i.test(value)
}

export function fileNameOf (value) {
  return typeof value === 'string' ? value.split('/').pop() : ''
}

export async function saveImage (file, userId, prefix = 'photo') {
  if (!file || typeof file === 'string') return { error: 'No se recibió una imagen.' }
  const extension = IMAGE_TYPES[file.type]
  if (!extension) return { error: 'Formato no soportado. Usá JPG, PNG o WebP.' }
  if (file.size > MAX_BYTES) return { error: 'La imagen supera los 5 MB.' }
  const dir = resolve(UPLOAD_DIR, String(userId))
  await mkdir(dir, { recursive: true })
  const name = `${prefix}-${randomUUID()}${extension}`
  await writeFile(resolve(dir, name), Buffer.from(await file.arrayBuffer()))
  return { path: `${userId}/${name}` }
}

export async function deleteImage (relativePath) {
  if (!isStoredPath(relativePath)) return
  try {
    await unlink(resolve(UPLOAD_DIR, relativePath))
  } catch {
    // Already gone: nothing to do.
  }
}
