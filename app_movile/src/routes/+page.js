import { redirect } from '@sveltejs/kit'
import { homeForSession } from '../lib/api/session.js'

export function load () {
  throw redirect(307, homeForSession())
}
