import { fail } from '@sveltejs/kit'
import { requireRole } from '#lib/server/auth.js'
import { incomeReport, voidPayment, todayISO, isDate } from '#lib/server/gym.js'

export async function load (event) {
  requireRole(event, ['admin'])
  const today = todayISO()
  const from = isDate(event.url.searchParams.get('from')) ? event.url.searchParams.get('from') : today.slice(0, 7) + '-01'
  const to = isDate(event.url.searchParams.get('to')) ? event.url.searchParams.get('to') : today
  return { from, to, report: await incomeReport({ from, to }) }
}

export const actions = {
  void: async event => {
    const user = requireRole(event, ['admin'])
    const data = await event.request.formData()
    const result = await voidPayment(Number(data.get('paymentId')), user.id, String(data.get('reason') || '').trim())
    if (result.error) return fail(400, { error: result.error })
    return { message: 'Pago anulado y membresía revertida.' }
  },
}
