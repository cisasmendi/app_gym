// Cliente fetch de la API openGym (v1) para la app móvil.
// - Base URL configurable por VITE_API_URL (sin barra final).
// - Access token Bearer; refresh transparente y single-flight ante 401.
// - Errores centralizados en ApiError con status/code/message/body.
// - Media autenticada: fetch blob -> object URL cacheado.
import {
  getSession, updateTokens, clearSession, onSessionChange, touchSession,
} from './session.js'

const RAW_BASE = (import.meta.env.VITE_API_URL || 'http://localhost:8080').replace(/\/+$/, '')
const API_PREFIX = '/api/v1'

export const API_BASE = RAW_BASE

export class ApiError extends Error {
  constructor (message, status = 0, code = 'error', body = null) {
    super(message || 'Error de conexión')
    this.name = 'ApiError'
    this.status = status
    this.code = code
    this.body = body
  }
}

let unauthorizedHandler = null
export function setUnauthorizedHandler (fn) {
  unauthorizedHandler = fn
}

let refreshPromise = null

async function parseResponseBody (response) {
  const type = response.headers.get('content-type') || ''
  if (response.status === 204) return null
  if (type.includes('application/json')) {
    try { return await response.json() } catch { return null }
  }
  const text = await response.text().catch(() => '')
  if (!text) return null
  try { return JSON.parse(text) } catch { return text }
}

function errorFrom (response, body) {
  const message = (body && typeof body === 'object' && (body.message || body.error || body.detail)) ||
    (typeof body === 'string' && body.trim()) ||
    response.statusText ||
    `Error ${response.status}`
  const code = (body && typeof body === 'object' && body.error) || `http_${response.status}`
  return new ApiError(String(message), response.status, String(code), body)
}

async function refreshAccessToken () {
  const { refreshToken } = getSession()
  if (!refreshToken) {
    clearSession()
    throw new ApiError('Sesión vencida. Ingresá nuevamente.', 401, 'missing_refresh')
  }
  if (!refreshPromise) {
    refreshPromise = (async () => {
      let response
      try {
        response = await fetch(`${RAW_BASE}${API_PREFIX}/auth/refresh`, {
          method: 'POST',
          headers: {
            Accept: 'application/json',
            'Content-Type': 'application/json',
            'X-Client': 'mobile',
          },
          body: JSON.stringify({ refreshToken }),
        })
      } catch {
        throw new ApiError('Sin conexión con el servidor.', 0, 'network')
      }
      const body = await parseResponseBody(response)
      if (!response.ok) {
        clearSession()
        throw errorFrom(response, body)
      }
      updateTokens({
        accessToken: body?.accessToken || null,
        refreshToken: body?.refreshToken || undefined,
      })
      return body
    })().finally(() => { refreshPromise = null })
  }
  return refreshPromise
}

export function apiUrl (path) {
  if (/^https?:\/\//i.test(path)) return path
  const clean = path.startsWith('/') ? path : `/${path}`
  return `${RAW_BASE}${API_PREFIX}${clean}`
}

/**
 * Llamada JSON/blob a la API. `path` es relativo a /api/v1 (ej: "/gyms/1/me").
 */
export async function apiFetch (path, options = {}) {
  const {
    method = 'GET',
    body,
    headers = {},
    auth = true,
    responseType = 'json',
    retry = true,
    signal,
    raw = false,
  } = options

  if (auth && !getSession().accessToken) {
    throw new ApiError('Iniciá sesión para continuar.', 401, 'unauthenticated')
  }
  if (auth) touchSession()

  const send = async () => {
    const finalHeaders = { Accept: 'application/json', ...headers }
    let finalBody
    if (body instanceof FormData || body instanceof Blob || body instanceof ArrayBuffer) {
      finalBody = body
    } else if (body !== undefined && body !== null) {
      if (!finalHeaders['Content-Type'] && !finalHeaders['content-type']) {
        finalHeaders['Content-Type'] = 'application/json'
      }
      finalBody = JSON.stringify(body)
    }
    if (auth) {
      const token = getSession().accessToken
      if (token) finalHeaders.Authorization = `Bearer ${token}`
    }
    try {
      return await fetch(apiUrl(path), {
        method,
        headers: finalHeaders,
        body: finalBody,
        signal,
      })
    } catch (error) {
      if (error?.name === 'AbortError') throw error
      throw new ApiError('Sin conexión con el servidor.', 0, 'network')
    }
  }

  let response = await send()

  if (response.status === 401 && auth && retry) {
    try {
      await refreshAccessToken()
    } catch (error) {
      unauthorizedHandler?.()
      throw error
    }
    response = await send()
    if (response.status === 401) {
      clearSession()
      unauthorizedHandler?.()
      const body = await parseResponseBody(response)
      throw errorFrom(response, body)
    }
  }

  if (!response.ok) {
    const errorBody = await parseResponseBody(response)
    throw errorFrom(response, errorBody)
  }

  if (raw) return response
  if (responseType === 'blob') return response.blob()
  const parsed = await parseResponseBody(response)
  if (responseType === 'text') return typeof parsed === 'string' ? parsed : (parsed == null ? '' : JSON.stringify(parsed))
  return parsed
}

export const apiGet = (path, options = {}) => apiFetch(path, { ...options, method: 'GET' })
export const apiPost = (path, body, options = {}) => apiFetch(path, { ...options, method: 'POST', body })
export const apiPut = (path, body, options = {}) => apiFetch(path, { ...options, method: 'PUT', body })
export const apiPatch = (path, body, options = {}) => apiFetch(path, { ...options, method: 'PATCH', body })
export const apiDelete = (path, options = {}) => apiFetch(path, { ...options, method: 'DELETE' })

// ------------------------------------------------------------------ media
// Los endpoints /gyms/{gymId}/media/{id} requieren Bearer. Se descarga el blob y se
// cachea el object URL por gym+asset. Soporta Range en backend; el video completo queda
// en memoria del WebView (límite 50 MB) y se puede seekear desde el blob.
const mediaCache = new Map()

export function mediaUrlFor (gymId, assetId) {
  if (!gymId || !assetId) return null
  return `/gyms/${gymId}/media/${assetId}`
}

export function getMediaBlobUrl (gymId, assetId) {
  if (!gymId || !assetId) return Promise.resolve(null)
  const key = `${gymId}:${assetId}`
  if (!mediaCache.has(key)) {
    const promise = apiFetch(mediaUrlFor(gymId, assetId), { responseType: 'blob' })
      .then(blob => {
        if (!blob || !blob.size) return null
        return { url: URL.createObjectURL(blob), blob }
      })
      .catch(error => {
        mediaCache.delete(key)
        throw error
      })
    mediaCache.set(key, promise)
  }
  return mediaCache.get(key).then(entry => entry?.url ?? null)
}

export function clearMediaCache () {
  for (const promise of mediaCache.values()) {
    promise.then(entry => {
      if (entry?.url) URL.revokeObjectURL(entry.url)
    }).catch(() => {})
  }
  mediaCache.clear()
}

onSessionChange(() => {
  // Al cambiar de usuario/sede se liberan los blobs descargados.
  clearMediaCache()
})
