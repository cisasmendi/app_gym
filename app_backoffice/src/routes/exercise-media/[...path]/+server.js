import { serveMedia, placeholderStill, emptyClip, isStillPath, isClipPath } from '#lib/server/media.js'

export async function GET ({ params }) {
  const relative = params.path || ''
  const real = await serveMedia(relative)
  if (real) return real
  if (isStillPath(relative)) return placeholderStill()
  if (isClipPath(relative)) return emptyClip()
  return new Response('Not found', { status: 404 })
}
