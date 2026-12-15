// Authentication, sesión BFF y guards de rol.
// Los tokens del backend viven en cookies httpOnly; el browser nunca ve el JWT.
import { createHmac, randomBytes, randomUUID, timingSafeEqual } from 'node:crypto'
import { redirect } from '@sveltejs/kit'
import { backendFetch, cookieValue } from './api.js'

export const SESSION_COOKIE = 'sid'
export const ACCESS_COOKIE = 'og_at'
export const REFRESH_COOKIE = 'og_rt'

const SESSION_MS = 8 * 60 * 60 * 1000 // 8 hours, sliding
const REFRESH_MAX_AGE = 30 * 24 * 60 * 60 // 30 días
const SECRET = process.env.SESSION_SECRET || randomBytes(32).toString('hex')

export const HOME = {
  admin: '/admin',
  manager: '/manager',
  owner: '/owner',
  socio: '/login',
}

export const homeFor = role => HOME[role] || '/login'

export const ROLE_LABEL = {
  admin: 'Administrador',
  manager: 'Manager',
  owner: 'Owner',
  socio: 'Socio',
}

const ROLE_MAP = { OWNER: 'admin', ADMIN: 'admin', MANAGER: 'manager', TRAINER: 'socio', SOCIO: 'socio' }

/** Rol local a partir del perfil del backend (`/auth/me`). */
export function localRole (me) {
  if (Array.isArray(me?.owners) && me.owners.length > 0) return 'admin'
  const gym = Array.isArray(me?.gyms) && me.gyms.length > 0 ? me.gyms[0] : null
  const backendRole = gym && gym.role ? String(gym.role).toUpperCase() : null
  return ROLE_MAP[backendRole] || 'socio'
}

/** Usuario de sesión (forma legacy que consumen las páginas). */
export function userFromMe (me) {
  return {
    id: me.userId,
    username: me.email,
    email: me.email,
    role: localRole(me),
    first_name: me.firstName ?? null,
    last_name: me.lastName ?? null,
    status: 'active',
    active: true,
  }
}

export function isOwner (me) {
  return Array.isArray(me?.owners) && me.owners.length > 0
}

// Tokens pendientes: `authenticate()` los deja acá y `createSession()` los
// consume en el mismo request. Sin cambios en la ruta de login.
const pendingTokens = new Map()

function rememberTokens (userId, tokens) {
  if (!userId || !tokens || !tokens.accessToken) return
  pendingTokens.set(String(userId), { ...tokens, at: Date.now() })
  if (pendingTokens.size > 200) {
    const cutoff = Date.now() - 60 * 1000
    for (const [key, value] of pendingTokens) if (value.at < cutoff) pendingTokens.delete(key)
  }
}

function takeTokens (userId) {
  const key = String(userId)
  const tokens = pendingTokens.get(key) || null
  pendingTokens.delete(key)
  return tokens
}

export async function authenticate (usernameInput, password) {
  const login = String(usernameInput || '').trim().toLowerCase()
  if (!login) return { error: 'Ingresá tu usuario o email.' }
  if (!password) return { error: 'Ingresá tu contraseña.' }

  // El backend acepta email o el local-part del email como usuario.
  const loginResult = await backendFetch('/auth/login', { method: 'POST', body: { email: login, password } })
  if (!loginResult.ok) return { error: loginError(loginResult) }

  const accessToken = loginResult.data && loginResult.data.accessToken
  const refreshToken = (loginResult.data && loginResult.data.refreshToken)
    || cookieValue(loginResult.cookies, 'og_refresh')
  if (!accessToken) return { error: 'El backend no devolvió un access token.' }

  const me = await backendFetch('/auth/me', { token: accessToken })
  if (!me.ok) return { error: 'No se pudo leer el perfil del backend.' }

  const user = userFromMe(me.data)
  rememberTokens(user.id, { accessToken, refreshToken })
  return { user }
}

function loginError (result) {
  const message = result && result.data && result.data.message
  if (result.status === 429) return message || 'Demasiados intentos. La cuenta quedó bloqueada 15 minutos.'
  if (result.status === 401) return message || 'Usuario o contraseña incorrectos.'
  if (result.status === 403) return message || 'La cuenta está desactivada. Contactá al administrador.'
  return message || 'No se pudo iniciar sesión.'
}

/* ------------------------------- sesión BFF ------------------------------- */

function sign (payload) {
  const body = Buffer.from(JSON.stringify(payload)).toString('base64url')
  const mac = createHmac('sha256', SECRET).update(body).digest('base64url')
  return `${body}.${mac}`
}

function unsign (value) {
  if (!value) return null
  const [body, mac] = String(value).split('.')
  if (!body || !mac) return null
  const expected = createHmac('sha256', SECRET).update(body).digest()
  const actual = Buffer.from(mac, 'base64url')
  if (expected.length !== actual.length || !timingSafeEqual(expected, actual)) return null
  try { return JSON.parse(Buffer.from(body, 'base64url').toString('utf8')) } catch { return null }
}

function cookieOptions (event, extra = {}) {
  return {
    path: '/',
    httpOnly: true,
    sameSite: 'lax',
    secure: event.url.protocol === 'https:',
    ...extra,
  }
}

function writeSessionCookie (event, userId, expires) {
  event.cookies.set(SESSION_COOKIE, sign({ u: userId, exp: expires.getTime() }), cookieOptions(event, { expires }))
}

function writeTokenCookies (event, tokens) {
  if (!tokens) return
  if (tokens.accessToken) {
    event.cookies.set(ACCESS_COOKIE, tokens.accessToken, cookieOptions(event, { maxAge: 60 * 60 }))
  }
  if (tokens.refreshToken) {
    event.cookies.set(REFRESH_COOKIE, tokens.refreshToken, cookieOptions(event, { maxAge: REFRESH_MAX_AGE }))
  }
}
export { writeTokenCookies as setTokenCookies }

export function createSession (userId, { ip = null, userAgent = null } = {}) {
  const expires = new Date(Date.now() + SESSION_MS)
  return {
    id: randomUUID() + randomBytes(8).toString('hex'),
    userId,
    expires,
    ip,
    userAgent,
    tokens: takeTokens(userId),
  }
}

export function setSessionCookie (event, session) {
  writeSessionCookie(event, session.userId, session.expires)
  writeTokenCookies(event, session.tokens || takeTokens(session.userId))
}

export function clearSessionCookie (event) {
  event.cookies.delete(SESSION_COOKIE, { path: '/' })
  event.cookies.delete(ACCESS_COOKIE, { path: '/' })
  event.cookies.delete(REFRESH_COOKIE, { path: '/' })
}

export function destroySession (event) {
  const refreshToken = event.cookies.get(REFRESH_COOKIE)
  if (refreshToken) {
    // Revocación en el backend; no bloquea el logout local.
    backendFetch('/auth/logout', { method: 'POST', headers: { 'X-Refresh-Token': refreshToken } })
      .catch(() => {})
  }
  clearSessionCookie(event)
}

/** Verifica la cookie firmada (sliding 8h) y devuelve `{ id }` del usuario backend. */
export function sessionUser (event) {
  const data = unsign(event.cookies.get(SESSION_COOKIE))
  if (!data || !data.u) return null
  if (Number(data.exp) <= Date.now()) {
    clearSessionCookie(event)
    return null
  }
  writeSessionCookie(event, data.u, new Date(Date.now() + SESSION_MS))
  return { id: Number(data.u) }
}

/** Refresh token rotativo contra el backend. Renueva cookies o cierra la sesión. */
export async function refreshSession (event) {
  const refreshToken = event.cookies.get(REFRESH_COOKIE)
  if (!refreshToken) return null

  const result = await backendFetch('/auth/refresh', { method: 'POST', body: { refreshToken } })
  const data = result.data || {}
  if (!result.ok || !data.accessToken) {
    clearSessionCookie(event)
    return null
  }

  writeTokenCookies(event, {
    accessToken: data.accessToken,
    refreshToken: data.refreshToken || refreshToken,
  })
  return data.accessToken
}

/** Llamada a la API con el access token de la sesión y refresh transparente. */
export async function apiFetch (event, path, { method = 'GET', body = null } = {}) {
  let result = await backendFetch(path, { method, body, token: event.cookies.get(ACCESS_COOKIE) })
  if (result.status === 401 && event.cookies.get(REFRESH_COOKIE)) {
    const token = await refreshSession(event)
    if (token) result = await backendFetch(path, { method, body, token })
  }
  return result
}

export function requireUser (event) {
  if (!event.locals.user) {
    const next = encodeURIComponent(event.url.pathname + event.url.search)
    throw redirect(303, `/login?next=${next}`)
  }
  return event.locals.user
}

export function requireRole (event, roles) {
  const user = requireUser(event)
  if (!roles.includes(user.role)) throw redirect(303, homeFor(user.role))
  return user
}

/** Área de owner: el perfil debe tener al menos un owner asociado. */
export function requireOwner (event) {
  const user = requireRole(event, ['admin'])
  if (!isOwner(event.locals.me)) throw redirect(303, '/admin')
  return user
}
