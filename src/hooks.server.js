import { sessionUser } from '#lib/server/auth.js'

export async function handle ({ event, resolve }) {
  event.locals.user = sessionUser(event)
  return resolve(event)
}
