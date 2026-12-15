// Cliente HTTP al backend Spring nuevo (openGym backend v1).
// El backoffice actúa como BFF: los tokens viven en cookies httpOnly y las
// llamadas a la API salen desde acá, nunca desde el browser.
const BASE = (process.env.BACKEND_URL || 'http://localhost:8080').replace(/\/+$/, '')

export { BASE as backendUrl }

import { AsyncLocalStorage } from 'node:async_hooks'

const requestStore = new AsyncLocalStorage()

/** Ejecuta el resto del request con su contexto (event, gym) accesible desde la capa de datos. */
export function runWithContext (ctx, fn) {
  return requestStore.run(ctx, fn)
}

export function currentContext () {
  return requestStore.getStore() || null
}

/**
 * Llama a /api/v1<path> del backend. Devuelve { ok, status, data, headers, cookies };
 * no lanza por respuestas 4xx/5xx (se inspeccionan en el caller).
 * `body` puede ser un objeto JSON o un FormData (subidas multipart).
 */
export async function backendFetch (path, { method = 'GET', token = null, body = null, headers: extraHeaders = null } = {}) {
  const headers = {}
  const isForm = typeof FormData !== 'undefined' && body instanceof FormData
  if (body !== null && body !== undefined && !isForm) headers['Content-Type'] = 'application/json'
  if (token) headers.Authorization = `Bearer ${token}`
  if (extraHeaders) Object.assign(headers, extraHeaders)

  const response = await fetch(BASE + '/api/v1' + path, {
    method,
    headers,
    body: body === null || body === undefined ? undefined : (isForm ? body : JSON.stringify(body)),
  })
  const text = await response.text()
  let data = null
  if (text) {
    try { data = JSON.parse(text) } catch { data = text }
  }
  const cookies = typeof response.headers.getSetCookie === 'function'
    ? response.headers.getSetCookie()
    : (response.headers.get('set-cookie') ? [response.headers.get('set-cookie')] : [])
  return { ok: response.ok, status: response.status, data, headers: response.headers, cookies }
}

/** Extrae el valor de una cookie de un arreglo de headers Set-Cookie. */
export function cookieValue (setCookies, name) {
  for (const line of setCookies || []) {
    const pair = String(line).split(';')[0]
    const eq = pair.indexOf('=')
    if (eq > 0 && pair.slice(0, eq).trim() === name) return pair.slice(eq + 1).trim()
  }
  return null
}
