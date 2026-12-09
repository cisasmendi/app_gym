import { requireRole } from '#lib/server/auth.js'

export function load (event) {
  const user = requireRole(event, ['admin'])
  return { user }
}
