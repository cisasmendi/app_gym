import { fail } from '@sveltejs/kit'
import { requireRole } from '#lib/server/auth.js'
import {
  currentShift, shiftSummary, listPlans, listSocios, membershipSummary,
  openShift, closeShift, chargeAtCashier, voidPayment, getPayment, toCents,
} from '#lib/server/gym.js'

export async function load (event) {
  requireRole(event, ['manager'])
  const q = String(event.url.searchParams.get('q') || '').trim()
  const [shift, plans, found] = await Promise.all([
    currentShift(),
    listPlans(),
    q ? listSocios(q) : Promise.resolve([]),
  ])
  const results = await Promise.all(found.slice(0, 25).map(async socio => ({
    ...socio,
    membership: await membershipSummary(socio.id),
  })))
  return { shift, summary: shiftSummary(shift), plans, q, results }
}

export const actions = {
  open: async event => {
    const user = requireRole(event, ['manager'])
    const data = await event.request.formData()
    const opening = toCents(data.get('opening') || 0)
    if (opening == null) return fail(400, { error: 'Monto inicial inválido.' })
    const result = await openShift(user.id, opening)
    if (result.error) return fail(400, { error: result.error })
    return { message: 'Turno de caja abierto.' }
  },

  close: async event => {
    const user = requireRole(event, ['manager'])
    const data = await event.request.formData()
    const counted = toCents(data.get('counted'))
    if (counted == null) return fail(400, { error: 'Ingresá el efectivo contado.' })
    const result = await closeShift(user.id, counted)
    if (result.error) return fail(400, { error: result.error })
    const difference = result.difference || 0
    const sign = difference === 0 ? 'sin diferencias' : difference > 0 ? 'con sobrante' : 'con faltante'
    return { message: `Caja cerrada ${sign}.` }
  },

  charge: async event => {
    const user = requireRole(event, ['manager'])
    const data = await event.request.formData()
    const result = await chargeAtCashier({
      managerId: user.id,
      userId: Number(data.get('userId')),
      planId: Number(data.get('planId')),
      method: String(data.get('method') || 'cash'),
    })
    if (result.error) return fail(400, { error: result.error })
    return { message: `Cobro registrado. Membresía extendida hasta ${result.endsOn}.` }
  },

  void: async event => {
    const user = requireRole(event, ['manager'])
    const data = await event.request.formData()
    const paymentId = Number(data.get('paymentId'))
    const [shift, payment] = await Promise.all([currentShift(), getPayment(paymentId)])
    if (!shift) return fail(400, { error: 'No hay turno abierto.' })
    if (!payment) return fail(400, { error: 'Pago inexistente.' })
    if (Number(payment.shift_id) !== Number(shift.id)) {
      return fail(400, { error: 'Solo podés anular cobros de tu turno abierto. Los de turnos cerrados los anula el administrador.' })
    }
    const result = await voidPayment(paymentId, user.id, String(data.get('reason') || '').trim())
    if (result.error) return fail(400, { error: result.error })
    return { message: 'Pago anulado y membresía revertida.' }
  },
}
