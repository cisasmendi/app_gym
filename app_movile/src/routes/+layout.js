import { redirect } from '@sveltejs/kit'
import {
  getSession, activeRole, activeGym, homeForSession, clearSession, isSessionIdle,
} from '../lib/api/session.js'

export const ssr = false
export const csr = true
export const prerender = false

// Guards del lado del cliente: sesión y rol por prefijo de ruta.
export function load ({ url }) {
  if (isSessionIdle()) {
    clearSession()
  }
  const session = getSession()
  const authed = !!(session.accessToken && session.user)
  const path = url.pathname
  const isLogin = path === '/login'

  if (!authed) {
    if (!isLogin) throw redirect(307, '/login')
    return {}
  }

  if (isLogin) throw redirect(307, homeForSession())

  const gym = activeGym()
  if (gym) {
    const role = activeRole()
    if (path.startsWith('/socio') && role !== 'SOCIO') throw redirect(307, '/trainer')
    if (path.startsWith('/trainer') && role === 'SOCIO') throw redirect(307, '/socio')
  }
  return {}
}
