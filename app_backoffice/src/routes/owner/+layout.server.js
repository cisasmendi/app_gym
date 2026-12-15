import { requireOwner } from '#lib/server/auth.js'

export function load (event) {
  const user = requireOwner(event)
  return { user }
}
