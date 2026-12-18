// Store de sesión/auth para Svelte. Envuelve src/lib/api/session.js y habla con
// /auth/login, /auth/me y /auth/logout del backend.
import { writable, get } from 'svelte/store'
import { apiFetch, clearMediaCache } from '../api/client.js'
import {
  getSession, setSession, clearSession, onSessionChange, activeRole, activeGym,
} from '../api/session.js'

const initialSession = getSession()
const hasSession = () => !!(getSession().accessToken && getSession().user)

function snapshot () {
  const session = getSession()
  const gym = activeGym()
  return {
    user: hasSession() ? session.user : null,
    gyms: hasSession() ? session.gyms : [],
    owners: hasSession() ? session.owners : [],
    activeGymId: hasSession() ? session.activeGymId : null,
    role: hasSession() ? activeRole() : null,
    activeGym: hasSession() ? gym : null,
    loading: false,
    ready: true,
    error: '',
  }
}

export const auth = writable(snapshot())

let knownToken = initialSession.accessToken
onSessionChange(() => {
  const session = getSession()
  const tokenChanged = knownToken !== session.accessToken
  knownToken = session.accessToken
  auth.update(state => ({ ...state, ...snapshot(), loading: false, error: state.error }))
  if (!tokenChanged) return
  if (!session.user) clearMediaCache()
})

export const homeForRole = role => (role === 'SOCIO' ? '/socio' : '/trainer')
export const homeForUser = () => {
  if (!hasSession()) return '/login'
  return getSession().activeGymId ? homeForRole(activeRole()) : '/login'
}

async function fetchMe () {
  const me = await apiFetch('/auth/me')
  const session = getSession()
  const gyms = Array.isArray(me?.gyms) ? me.gyms : []
  const owners = Array.isArray(me?.owners) ? me.owners : []
  const preferred = Number(
    typeof localStorage !== 'undefined' ? localStorage.getItem('opengym.activeGym') : NaN
  )
  const activeGymId = gyms.some(g => g.gymId === session.activeGymId)
    ? session.activeGymId
    : gyms.some(g => g.gymId === preferred)
      ? preferred
      : gyms[0]?.gymId ?? null
  setSession({
    user: {
      userId: me.userId,
      email: me.email,
      firstName: me.firstName,
      lastName: me.lastName,
    },
    gyms,
    owners,
    activeGymId,
  })
  return getSession()
}

export async function login (identifier, password) {
  auth.update(s => ({ ...s, loading: true, error: '' }))
  try {
    const data = await apiFetch('/auth/login', {
      method: 'POST',
      auth: false,
      headers: { 'X-Client': 'mobile' },
      body: {
        email: String(identifier || '').trim(),
        password: String(password || ''),
        device: 'mobile',
      },
    })
    setSession({
      accessToken: data.accessToken,
      refreshToken: data.refreshToken,
      user: {
        userId: data.userId,
        email: data.email,
        firstName: data.firstName,
        lastName: data.lastName,
      },
      gyms: [],
      owners: [],
      activeGymId: null,
    })
    await fetchMe()
    auth.update(s => ({ ...s, loading: false, error: '' }))
    return getSession()
  } catch (error) {
    auth.update(s => ({ ...s, loading: false, error: error?.message || 'No se pudo iniciar sesión.' }))
    throw error
  }
}

/** Sedes activas para el registro publico (HU-01). */
export async function publicGyms () {
  const data = await apiFetch('/auth/gyms', { auth: false })
  return Array.isArray(data?.items) ? data.items : []
}

/** HU-01: crea la cuenta de socio; luego el caller inicia sesion. */
export async function register (payload) {
  return apiFetch('/auth/register', {
    method: 'POST',
    auth: false,
    headers: { 'X-Client': 'mobile' },
    body: payload,
  })
}

/** HU-04: solicita recuperacion de contrasena (respuesta generica). */
export async function forgotPassword (email) {
  return apiFetch('/auth/forgot-password', {
    method: 'POST',
    auth: false,
    body: { email: String(email || '').trim() },
  })
}

/** HU-04: define nueva contrasena con token de un solo uso. */
export async function resetPassword (token, password) {
  return apiFetch('/auth/reset-password', {
    method: 'POST',
    auth: false,
    body: { token: String(token || '').trim(), password: String(password || '') },
  })
}

/** Revalida la sesión contra /auth/me al arrancar la app. */
export async function refreshMe () {
  if (!hasSession()) {
    auth.set(snapshot())
    return null
  }
  try {
    const session = await fetchMe()
    auth.update(s => ({ ...s, ...snapshot(), error: '' }))
    return session
  } catch (error) {
    // Sin red se conserva la sesión local; un 401 ya fue limpiado por el cliente.
    if (error?.status === 401 || error?.status === 403) clearSession()
    auth.update(s => ({ ...s, ...snapshot(), error: error?.status === 0 ? '' : (error?.message || '') }))
    return hasSession() ? getSession() : null
  }
}

export async function logout () {
  const token = getSession().refreshToken
  try {
    await apiFetch('/auth/logout', {
      method: 'POST',
      auth: false,
      headers: token ? { 'X-Refresh-Token': token } : {},
    })
  } catch { /* sin red: se limpia igual */ }
  clearSession()
  clearMediaCache()
  auth.set(snapshot())
}

export function selectGym (gymId) {
  const session = getSession()
  if (!session.gyms.some(g => g.gymId === gymId)) return
  setSession({ activeGymId: gymId })
  if (typeof localStorage !== 'undefined') localStorage.setItem('opengym.activeGym', String(gymId))
}

export function updateLocalUser (patch) {
  const session = getSession()
  if (!session.user) return
  setSession({ user: { ...session.user, ...patch } })
}

export const currentSession = () => getSession()
