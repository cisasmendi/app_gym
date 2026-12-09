import { redirect } from '@sveltejs/kit'
import { homeFor } from '#lib/server/auth.js'

export function load ({ locals }) {
  if (!locals.user) throw redirect(303, '/login')
  throw redirect(303, homeFor(locals.user.role))
}
