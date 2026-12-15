import { fail } from '@sveltejs/kit'
import { requireRole } from '#lib/server/auth.js'
import {
  occupancy, todayVisits, recentAttempts, currentShift, listSocios,
  membershipSummary, checkIn, checkOut,
} from '#lib/server/gym.js'

export async function load (event) {
  requireRole(event, ['manager'])
  const q = String(event.url.searchParams.get('q') || '').trim()
  const [inside, today, attempts, shift, found] = await Promise.all([
    occupancy(),
    todayVisits(30),
    recentAttempts(15),
    currentShift(),
    q ? listSocios(q) : Promise.resolve([]),
  ])
  const results = await Promise.all(found.slice(0, 25).map(async socio => ({
    ...socio,
    membership: await membershipSummary(socio.id),
    facePhotos: 0,
  })))
  return { q, results, inside, today, attempts, shift }
}

export const actions = {
  enter: async event => {
    const user = requireRole(event, ['manager'])
    const data = await event.request.formData()
    const userId = Number(data.get('userId'))
    const method = data.get('method') === 'facial' ? 'facial' : 'manual'
    const result = await checkIn(userId, { method, authorizedBy: user.id })
    if (result.error) return fail(400, { error: result.error })
    return { message: method === 'facial' ? 'Ingreso facial registrado.' : 'Ingreso manual registrado.' }
  },

  exit: async event => {
    const user = requireRole(event, ['manager'])
    const data = await event.request.formData()
    const userId = Number(data.get('userId'))
    const result = await checkOut(userId, { method: 'manual', authorizedBy: user.id })
    if (result.error) return fail(400, { error: result.error })
    return { message: 'Salida registrada.' }
  },
}
