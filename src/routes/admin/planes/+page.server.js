import { fail } from '@sveltejs/kit'
import { requireRole } from '#lib/server/auth.js'
import { listPlans, savePlan } from '#lib/server/gym.js'

export function load (event) {
  requireRole(event, ['admin'])
  return { plans: listPlans(true) }
}

export const actions = {
  save: async event => {
    const user = requireRole(event, ['admin'])
    const data = await event.request.formData()
    const result = savePlan({
      id: data.get('id') ? Number(data.get('id')) : null,
      name: String(data.get('name') || ''),
      description: String(data.get('description') || ''),
      price: String(data.get('price') || ''),
      active: data.get('active') === 'on',
    }, user.id)
    if (result.error) return fail(400, { error: result.error })
    return { message: data.get('id') ? 'Plan actualizado.' : 'Plan creado.' }
  },
}
