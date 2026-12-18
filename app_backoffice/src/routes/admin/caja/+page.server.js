import { fail } from '@sveltejs/kit'
import { requireRole } from '#lib/server/auth.js'
import { listCashShifts, correctCashShift, toCents } from '#lib/server/gym.js'

export async function load (event) {
  requireRole(event, ['admin'])
  const shifts = await listCashShifts({ limit: 100 })
  return { shifts }
}

export const actions = {
  correct: async event => {
    requireRole(event, ['admin'])
    const data = await event.request.formData()
    const id = Number(data.get('shiftId'))
    const counted = toCents(data.get('counted'))
    if (!id || counted == null) return fail(400, { error: 'Monto contado inválido.' })
    const result = await correctCashShift(id, {
      counted_cents: counted,
      reason: String(data.get('reason') || '').trim(),
    })
    if (result.error) return fail(400, { error: result.error })
    return { message: 'Turno corregido y auditado.' }
  },
}
