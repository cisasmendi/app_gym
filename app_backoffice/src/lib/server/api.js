// Cliente HTTP al backend Spring nuevo (openGym backend v1).
// El backoffice sigue leyendo sus datos de la SQLite local en este paso; pero la
// validacion de credenciales y la identidad pasan por aca.
const BASE = (process.env.BACKEND_URL || 'http://localhost:8080').replace(/\/+$/, '')

export { BASE as backendUrl }

/**
 * Llama a /api/v1<path> del backend. Devuelve { ok, status, data }; no lanza por
 * respuestas 4xx/5xx (se inspeccionan en el caller).
 */
export async function backendFetch (path, { method = 'GET', token = null, body = null } = {}) {
  const headers = {}
  if (body !== null && body !== undefined) headers['Content-Type'] = 'application/json'
  if (token) headers.Authorization = `Bearer ${token}`

  const response = await fetch(BASE + '/api/v1' + path, {
    method,
    headers,
    body: body === null || body === undefined ? undefined : JSON.stringify(body),
  })
  const text = await response.text()
  let data = null
  if (text) {
    try { data = JSON.parse(text) } catch { data = text }
  }
  return { ok: response.ok, status: response.status, data }
}
