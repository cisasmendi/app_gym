import { sessionUser, userFromMe, apiFetch, clearSessionCookie } from '#lib/server/auth.js'
import { runWithContext } from '#lib/server/api.js'

export const GYM_COOKIE = 'gymId'

/** Sedes del usuario: por owner (todas) y por pertenencia directa (gym_users). */
async function resolveGyms (event, me) {
  const owners = Array.isArray(me.owners) ? me.owners : []
  const claims = Array.isArray(me.gyms) ? me.gyms : []
  const byId = new Map()

  for (const ownerId of owners) {
    let res = null
    try { res = await apiFetch(event, `/owners/${ownerId}/gyms`) } catch { res = null }
    if (res && res.ok && res.data && Array.isArray(res.data.items)) {
      for (const g of res.data.items) {
        byId.set(Number(g.id), {
          gymId: Number(g.id),
          name: g.name,
          slug: g.slug,
          role: 'OWNER',
          ownerId: Number(ownerId),
        })
      }
    }
  }

  for (const claim of claims) {
    const id = Number(claim.gymId)
    if (!id) continue
    const role = String(claim.role || '').toUpperCase()
    const current = byId.get(id)
    if (current) {
      // El owner conserva acceso total a todas sus sedes.
      if (current.role !== 'OWNER') byId.set(id, { ...current, role })
      continue
    }
    let gym = { gymId: id, name: `Sede ${id}`, slug: null, role, ownerId: null }
    let res = null
    try { res = await apiFetch(event, `/gyms/${id}`) } catch { res = null }
    if (res && res.ok && res.data) {
      gym = {
        gymId: id,
        name: res.data.name || gym.name,
        slug: res.data.slug || null,
        role,
        ownerId: res.data.ownerId ?? null,
      }
    }
    byId.set(id, gym)
  }

  return [...byId.values()].sort((a, b) => String(a.name).localeCompare(String(b.name)))
}

export async function handle ({ event, resolve }) {
  const session = sessionUser(event)
  event.locals.user = null
  event.locals.me = null
  event.locals.owners = []
  event.locals.gyms = []
  event.locals.gym = null

  if (session) {
    let me = null
    try { me = await apiFetch(event, '/auth/me') } catch { me = null }

    if (me && me.status === 401) {
      // Sesión revocada o refresh inválido en el backend.
      clearSessionCookie(event)
    } else if (me && me.ok && me.data) {
      const user = userFromMe(me.data)
      if (Number(me.data.userId) !== Number(session.id) || user.role === 'socio') {
        // El backoffice es solo para staff: el socio usa la app móvil.
        clearSessionCookie(event)
      } else {
        event.locals.me = me.data
        event.locals.user = user
        event.locals.owners = Array.isArray(me.data.owners) ? me.data.owners : []
        event.locals.gyms = await resolveGyms(event, me.data)

        const requested = Number(event.cookies.get(GYM_COOKIE))
        const chosen = event.locals.gyms.find(g => g.gymId === requested) || event.locals.gyms[0] || null
        event.locals.gym = chosen
      }
    }
  }

  return runWithContext(
    { event, user: event.locals.user, gym: event.locals.gym, me: event.locals.me },
    () => resolve(event),
  )
}
