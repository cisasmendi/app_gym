import { fail } from '@sveltejs/kit'
import { requireRole } from '#lib/server/auth.js'
import {
  occupancy, todayVisits, recentAttempts, currentShift, listSocios,
  membershipSummary, countFacePhotos, checkIn, checkOut,
} from '#lib/server/gym.js'

export function load (event) {
  const user = requireRole(event, ['manager'])
  const q = String(event.url.searchParams.get('q') || '').trim()
  const results = q
    ? listSocios(q).slice(0, 25).map(socio => ({
        ...socio,
        membership: membershipSummary(socio.id),
        facePhotos: countFacePhotos(socio.id),
      }))
    : []
  return {
    q,
    results,
    inside: occupancy(),
    today: todayVisits(30),
    attempts: recentAttempts(15),
    shift: currentShift(user.id),
  }
}

export const actions = {
  enter: async event => {
    const user = requireRole(event, ['manager'])
    const data = await event.request.formData()
    const userId = Number(data.get('userId'))
    const method = data.get('method') === 'facial' ? 'facial' : 'manual'
    const result = checkIn(userId, { method, authorizedBy: user.id })
    if (result.error) return fail(400, { error: result.error })
    return { message: method === 'facial' ? 'Ingreso facial registrado.' : 'Ingreso manual registrado.' }
  },

  exit: async event => {
    const user = requireRole(event, ['manager'])
    const data = await event.request.formData()
    const userId = Number(data.get('userId'))
    const result = checkOut(userId, { method: 'manual', authorizedBy: user.id })
    if (result.error) return fail(400, { error: result.error })
    return { message: 'Salida registrada.' }
  },
}
