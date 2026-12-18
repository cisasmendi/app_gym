import { requireOwner } from '#lib/server/auth.js'
import { completeMpOAuth } from '#lib/server/gym.js'

export async function load (event) {
  requireOwner(event)
  const ownerId = Array.isArray(event.locals.owners) ? event.locals.owners[0] : null
  if (!ownerId) return { ok: false, error: 'No tenés owner asociado.' }
  const code = event.url.searchParams.get('code') || ''
  const state = event.url.searchParams.get('state') || ''
  const result = await completeMpOAuth(ownerId, code, state)
  if (result.error) return { ok: false, error: result.error }
  return { ok: true, error: null }
}
