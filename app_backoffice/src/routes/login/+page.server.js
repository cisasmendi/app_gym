import { fail, redirect } from '@sveltejs/kit'
import { authenticate, createSession, setSessionCookie, homeFor } from '#lib/server/auth.js'

export function load ({ locals }) {
  if (locals.user) throw redirect(303, homeFor(locals.user.role))
  return {}
}

export const actions = {
  default: async event => {
    const data = await event.request.formData()
    const username = String(data.get('username') || '').trim()
    const password = String(data.get('password') || '')
    if (!username || !password) {
      return fail(400, { username, error: 'Completá usuario y contraseña.' })
    }
    const result = await authenticate(username, password)
    if (result.error) return fail(400, { username, error: result.error })
    if (result.user.role === 'socio') {
      return fail(403, { username, error: 'El portal de socios se usa desde la app móvil.' })
    }

    let ip = null
    try { ip = event.getClientAddress() } catch { /* not available in some adapters */ }
    const session = createSession(result.user.id, {
      ip,
      userAgent: event.request.headers.get('user-agent'),
    })
    setSessionCookie(event, session)
    throw redirect(303, homeFor(result.user.role))
  },
}
