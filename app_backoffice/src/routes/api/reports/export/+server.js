import { backendUrl } from '#lib/server/api.js'
import { ACCESS_COOKIE, refreshSession } from '#lib/server/auth.js'

function proxy (event, token) {
  const { searchParams } = event.url
  const report = encodeURIComponent(searchParams.get('report') || 'income')
  const format = encodeURIComponent(searchParams.get('format') || 'csv')
  const from = searchParams.get('from')
  const to = searchParams.get('to')
  const qs = new URLSearchParams({ report, format })
  if (from) qs.set('from', from)
  if (to) qs.set('to', to)
  const headers = {}
  if (token) headers.Authorization = `Bearer ${token}`
  return fetch(`${backendUrl}/api/v1/gyms/${event.locals.gym.gymId}/reports/export?${qs}`, { headers })
}

export async function GET (event) {
  if (!event.locals.user) return new Response('No autorizado', { status: 401 })
  if (!event.locals.gym) return new Response('Sin sede seleccionada', { status: 400 })
  const role = String(event.locals.user.role || '').toLowerCase()
  if (!['admin', 'manager'].includes(role)) return new Response('No autorizado', { status: 403 })

  let res = await proxy(event, event.cookies.get(ACCESS_COOKIE))
  if (res.status === 401) {
    const token = await refreshSession(event)
    if (token) res = await proxy(event, token)
  }
  if (!res.ok) return new Response(null, { status: res.status })

  const headers = new Headers()
  for (const name of ['content-type', 'content-disposition', 'content-length']) {
    const value = res.headers.get(name)
    if (value) headers.set(name, value)
  }
  return new Response(res.body, { status: res.status, headers })
}
