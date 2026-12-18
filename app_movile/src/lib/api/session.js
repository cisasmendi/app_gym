// Sesión persistida del cliente móvil: access token, refresh token (rotativo) y datos
// de usuario/sedes devueltos por /auth/me. Solo tokens del backend; no hay sesión propia.
const STORAGE_KEY = 'opengym.session.v1'

const EMPTY = Object.freeze({
  accessToken: null,
  refreshToken: null,
  user: null,
  owners: [],
  gyms: [],
  activeGymId: null,
  lastActivityAt: null,
})

const INACTIVITY_MS = 30 * 60 * 1000

function read () {
  if (typeof localStorage === 'undefined') return { ...EMPTY }
  try {
    const raw = localStorage.getItem(STORAGE_KEY)
    if (!raw) return { ...EMPTY }
    const parsed = JSON.parse(raw)
    if (!parsed || typeof parsed !== 'object') return { ...EMPTY }
    return {
      accessToken: parsed.accessToken || null,
      refreshToken: parsed.refreshToken || null,
      user: parsed.user || null,
      owners: Array.isArray(parsed.owners) ? parsed.owners : [],
      gyms: Array.isArray(parsed.gyms) ? parsed.gyms : [],
      activeGymId: parsed.activeGymId ?? null,
      lastActivityAt: Number(parsed.lastActivityAt) || null,
    }
  } catch {
    return { ...EMPTY }
  }
}

let current = read()
const listeners = new Set()

function persist () {
  if (typeof localStorage === 'undefined') return
  try {
    if (!current.accessToken && !current.refreshToken && !current.user) {
      localStorage.removeItem(STORAGE_KEY)
    } else {
      localStorage.setItem(STORAGE_KEY, JSON.stringify(current))
    }
  } catch { /* almacenamiento lleno o bloqueado */ }
}

function notify () {
  for (const listener of listeners) {
    try { listener(current) } catch { /* noop */ }
  }
}

export const getSession = () => current

export function setSession (patch) {
  current = { ...current, ...patch, lastActivityAt: patch.lastActivityAt ?? Date.now() }
  if (!current.gyms?.some(g => g.gymId === current.activeGymId)) {
    current.activeGymId = current.gyms?.[0]?.gymId ?? null
  }
  persist()
  notify()
  return current
}

export function updateTokens ({ accessToken, refreshToken }) {
  current = {
    ...current,
    accessToken: accessToken ?? current.accessToken,
    refreshToken: refreshToken ?? current.refreshToken,
    lastActivityAt: Date.now(),
  }
  persist()
  notify()
  return current
}

/** HU-29: registra actividad del usuario para expirar sesión por inactividad. */
export function touchSession () {
  if (!current.accessToken && !current.refreshToken) return
  current = { ...current, lastActivityAt: Date.now() }
  persist()
}

/** HU-29: expira la sesión móvil tras 30 minutos sin actividad. */
export function isSessionIdle (maxIdleMs = INACTIVITY_MS) {
  if (!current.accessToken && !current.refreshToken) return false
  if (!current.lastActivityAt) return false
  return Date.now() - current.lastActivityAt > maxIdleMs
}

export function clearSession () {
  current = { ...EMPTY }
  persist()
  notify()
}

export function onSessionChange (listener) {
  listeners.add(listener)
  return () => listeners.delete(listener)
}

export const activeGym = () =>
  current.gyms.find(g => g.gymId === current.activeGymId) || null

export const activeRole = () => activeGym()?.role ?? null

export const homeForSession = () => {
  if (!current.user) return '/login'
  if (!current.activeGymId) return '/login'
  return activeRole() === 'SOCIO' ? '/socio' : '/trainer'
}
