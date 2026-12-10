// Authentication, sessions and role guards.
import { randomBytes, randomUUID, scryptSync, timingSafeEqual } from 'node:crypto'
import { redirect } from '@sveltejs/kit'
import { getDb } from './db.js'
import { backendFetch } from './api.js'

export const SESSION_COOKIE = 'sid'
const SESSION_MS = 8 * 60 * 60 * 1000 // 8 hours, sliding
const MAX_FAILED = 5
const LOCK_MS = 15 * 60 * 1000

export const HOME = {
  admin: '/admin',
  manager: '/manager',
  socio: '/socio',
}

export const homeFor = role => HOME[role] || '/login'

export const ROLE_LABEL = {
  admin: 'Administrador',
  manager: 'Manager',
  socio: 'Socio',
}

export function hashPassword (password) {
  const salt = randomBytes(16).toString('hex')
  const hash = scryptSync(String(password), salt, 64).toString('hex')
  return `scrypt$${salt}$${hash}`
}

export function verifyPassword (password, stored) {
  const [algorithm, salt, hash] = String(stored || '').split('$')
  if (algorithm !== 'scrypt' || !salt || !hash) return false
  const expected = Buffer.from(hash, 'hex')
  const actual = scryptSync(String(password), salt, 64)
  return expected.length === actual.length && timingSafeEqual(expected, actual)
}

const publicUser = row => {
  if (!row) return null
  return {
    id: row.id,
    username: row.username,
    email: row.email,
    role: row.role,
    first_name: row.first_name,
    last_name: row.last_name,
    dni: row.dni,
    birth_date: row.birth_date,
    phone: row.phone,
    photo_path: row.photo_path,
    status: row.status,
    active: !!row.active,
    consent_at: row.consent_at,
    consent_version: row.consent_version,
    created_at: row.created_at,
    last_login_at: row.last_login_at,
  }
}
export { publicUser }

export function getUserById (id) {
  return publicUser(getDb().prepare('SELECT * FROM users WHERE id = ?').get(id))
}

export async function authenticate (usernameInput, password) {
  const login = String(usernameInput || '').trim().toLowerCase()
  if (!login) return { error: 'Ingresá tu usuario o email.' }
  if (!password) return { error: 'Ingresá tu contraseña.' }

  // El backend autentica por email; si escribieron un username local, lo resolvemos a email.
  let email = login
  if (!login.includes('@')) {
    try {
      const row = getDb().prepare('SELECT email FROM users WHERE lower(username) = ? LIMIT 1').get(login)
      if (row && row.email) email = String(row.email).toLowerCase()
    } catch { /* sin DB local: se intenta igual con el texto ingresado */ }
  }

  const loginResult = await backendFetch('/auth/login', { method: 'POST', body: { email, password } })
  if (!loginResult.ok) return { error: loginError(loginResult) }

  const me = await backendFetch('/auth/me', { token: loginResult.data && loginResult.data.accessToken })
  if (!me.ok) return { error: 'No se pudo leer el perfil del backend.' }

  return { user: mirrorUser(me.data, loginResult.data) }
}

const ROLE_MAP = { OWNER: 'admin', ADMIN: 'admin', MANAGER: 'manager', TRAINER: 'socio', SOCIO: 'socio' }

function localRole (me) {
  if (Array.isArray(me.owners) && me.owners.length > 0) return 'admin' // dueño: accede a todo
  const gym = Array.isArray(me.gyms) && me.gyms.length > 0 ? me.gyms[0] : null
  const backendRole = gym && gym.role ? String(gym.role).toUpperCase() : null
  return ROLE_MAP[backendRole] || 'socio'
}

/** Refleja el usuario del backend en la SQLite local (mismo email = mismo usuario). */
function mirrorUser (me, login) {
  const db = getDb()
  const email = String((me && me.email) || (login && login.email) || '').trim().toLowerCase()
  let row = db.prepare('SELECT * FROM users WHERE lower(email) = ? LIMIT 1').get(email)
  if (!row) row = db.prepare('SELECT * FROM users WHERE lower(username) = ? LIMIT 1').get(email)

  const first = (me && me.firstName) || null
  const last = (me && me.lastName) || null
  const nowIso = new Date().toISOString()

  if (row) {
    db.prepare(`UPDATE users
        SET first_name = COALESCE(?, first_name), last_name = COALESCE(?, last_name),
            active = 1, status = 'active', last_login_at = ?
      WHERE id = ?`).run(first, last, nowIso, row.id)
    return getUserById(row.id)
  }

  const result = db.prepare(`INSERT INTO users
      (username, email, password_hash, role, first_name, last_name, status, active, created_at, last_login_at)
      VALUES (?, ?, ?, ?, ?, ?, 'active', 1, ?, ?)`)
    .run(email, email, `remote$${randomBytes(16).toString('hex')}`, localRole(me),
      first, last, nowIso, nowIso)
  return getUserById(Number(result.lastInsertRowid))
}

function loginError (result) {
  const message = result && result.data && result.data.message
  if (result.status === 429) return message || 'Demasiados intentos. La cuenta quedó bloqueada 15 minutos.'
  if (result.status === 401) return message || 'Usuario o contraseña incorrectos.'
  if (result.status === 403) return message || 'La cuenta está desactivada. Contactá al administrador.'
  return message || 'No se pudo iniciar sesión.'
}

export function createSession (userId, { ip = null, userAgent = null } = {}) {
  const now = new Date()
  const expires = new Date(now.getTime() + SESSION_MS)
  const id = randomUUID() + randomUUID().replaceAll('-', '')
  getDb().prepare(`
    INSERT INTO sessions (id, user_id, created_at, last_seen_at, expires_at, ip, user_agent)
    VALUES (?, ?, ?, ?, ?, ?, ?)
  `).run(id, userId, now.toISOString(), now.toISOString(), expires.toISOString(), ip, userAgent)
  return { id, expires }
}

export function setSessionCookie (event, session) {
  event.cookies.set(SESSION_COOKIE, session.id, {
    path: '/',
    httpOnly: true,
    sameSite: 'lax',
    secure: event.url.protocol === 'https:',
    expires: session.expires,
  })
}

export function clearSessionCookie (event) {
  event.cookies.delete(SESSION_COOKIE, { path: '/' })
}

export function destroySession (event) {
  const sid = event.cookies.get(SESSION_COOKIE)
  if (sid) getDb().prepare('DELETE FROM sessions WHERE id = ?').run(sid)
  clearSessionCookie(event)
}

/** Resolve the session cookie into a fresh `locals.user` (sliding 8h expiry). */
export function sessionUser (event) {
  const sid = event.cookies.get(SESSION_COOKIE)
  if (!sid) return null
  const db = getDb()
  const row = db.prepare(`
    SELECT u.*, s.id AS session_id, s.expires_at
      FROM sessions s
      JOIN users u ON u.id = s.user_id
     WHERE s.id = ?
  `).get(sid)

  const now = Date.now()
  if (!row || !row.active || Date.parse(row.expires_at) <= now) {
    if (row) db.prepare('DELETE FROM sessions WHERE id = ?').run(sid)
    clearSessionCookie(event)
    return null
  }

  const expires = new Date(now + SESSION_MS)
  db.prepare('UPDATE sessions SET last_seen_at = ?, expires_at = ? WHERE id = ?')
    .run(new Date(now).toISOString(), expires.toISOString(), sid)
  setSessionCookie(event, { id: sid, expires })
  return publicUser(row)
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

export function audit (userId, action, entity = null, entityId = null, detail = null) {
  try {
    getDb().prepare(
      'INSERT INTO audit_log (user_id, action, entity, entity_id, detail, at) VALUES (?, ?, ?, ?, ?, ?)'
    ).run(userId ?? null, action, entity, entityId == null ? null : String(entityId),
      detail == null ? null : (typeof detail === 'string' ? detail : JSON.stringify(detail)),
      new Date().toISOString())
  } catch {
    // Auditing must never break the user flow.
  }
}
