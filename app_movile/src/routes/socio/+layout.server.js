import { requireRole } from '#lib/server/auth.js'

export function load (event) {
  const user = requireRole(event, ['socio'])
  return { user }
}
