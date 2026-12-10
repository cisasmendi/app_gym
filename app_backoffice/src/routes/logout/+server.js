import { redirect } from '@sveltejs/kit'
import { destroySession } from '#lib/server/auth.js'

export function POST (event) {
  destroySession(event)
  throw redirect(303, '/login')
}
