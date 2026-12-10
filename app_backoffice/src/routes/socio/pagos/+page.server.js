import { fail } from '@sveltejs/kit'
import { requireRole } from '#lib/server/auth.js'
import { listPlans, listPayments, membershipSummary, createMercadoPagoPayment } from '#lib/server/gym.js'

export function load (event) {
  const user = requireRole(event, ['socio'])
  return {
    plans: listPlans(),
    payments: listPayments({ userId: user.id, limit: 100 }),
    summary: membershipSummary(user.id),
  }
}

export const actions = {
  mercadopago: async event => {
    const user = requireRole(event, ['socio'])
    const data = await event.request.formData()
    const planId = Number(data.get('planId'))
    const result = createMercadoPagoPayment(user.id, planId)
    if (result.error) return fail(400, { error: result.error })
    return { message: result.message }
  },
}
