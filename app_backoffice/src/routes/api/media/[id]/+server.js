import { backendUrl } from '#lib/server/api.js'
import { ACCESS_COOKIE, refreshSession } from '#lib/server/auth.js'

function proxy (event, id, token) {
  const headers = {}
  if (token) headers.Authorization = `Bearer ${token}`
  const range = event.request.headers.get('range')
  if (range) headers.Range = range
  return fetch(`${backendUrl}/api/v1/gyms/${event.locals.gym.gymId}/media/${id}`, { headers })
}

export async function GET (event) {
  if (!event.locals.user) return new Response('No autorizado', { status: 401 })
  if (!event.locals.gym) return new Response('Sin sede seleccionada', { status: 400 })
  const id = encodeURIComponent(event.params.id)

  let res = await proxy(event, id, event.cookies.get(ACCESS_COOKIE))
  if (res.status === 401) {
    const token = await refreshSession(event)
    if (token) res = await proxy(event, id, token)
  }
  if (!res.ok) return new Response(null, { status: res.status })

  const headers = new Headers()
  for (const name of ['content-type', 'content-length', 'content-range', 'accept-ranges']) {
    const value = res.headers.get(name)
    if (value) headers.set(name, value)
  }
  return new Response(res.body, { status: res.status, headers })
}
