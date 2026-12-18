import { fail, redirect } from '@sveltejs/kit'
import { requireOwner } from '#lib/server/auth.js'
import {
  ownerGyms, ownerSummary, mpStatus, saasPlans, saasSubscription, saasPayments,
  createGym, connectMp, disconnectMp, saasSubscribe, mpConnectUrl,
} from '#lib/server/gym.js'

const ownerIdOf = event => (Array.isArray(event.locals.owners) ? event.locals.owners[0] : null)

export async function load (event) {
  requireOwner(event)
  const ownerId = ownerIdOf(event)
  const [gyms, summary, mp, plans, subscription, payments] = await Promise.all([
    ownerGyms(ownerId),
    ownerSummary(ownerId),
    mpStatus(ownerId),
    saasPlans(),
    saasSubscription(ownerId),
    saasPayments(ownerId),
  ])
  return { ownerId, gyms, summary, mp, plans, subscription, payments }
}

export const actions = {
  createGym: async event => {
    requireOwner(event)
    const data = await event.request.formData()
    const result = await createGym(ownerIdOf(event), {
      name: data.get('name'),
      slug: data.get('slug'),
      timezone: data.get('timezone'),
      currency: data.get('currency'),
      grace_days: data.get('grace_days'),
      address: data.get('address'),
    })
    if (result.error) return fail(400, { error: result.error })
    return { message: 'Sede creada.' }
  },

  connectMp: async event => {
    requireOwner(event)
    const data = await event.request.formData()
    const result = await connectMp(ownerIdOf(event), {
      access_token: data.get('access_token'),
      refresh_token: data.get('refresh_token'),
      mp_user_id: data.get('mp_user_id'),
      live_mode: data.get('live_mode'),
    })
    if (result.error) return fail(400, { error: result.error })
    return { message: 'Mercado Pago conectado.' }
  },

  oauthMp: async event => {
    requireOwner(event)
    const result = await mpConnectUrl(ownerIdOf(event))
    if (result.error) return fail(400, { error: result.error })
    throw redirect(303, result.url)
  },

  disconnectMp: async event => {
    requireOwner(event)
    const result = await disconnectMp(ownerIdOf(event))
    if (result.error) return fail(400, { error: result.error })
    return { message: 'Mercado Pago desconectado.' }
  },

  subscribe: async event => {
    requireOwner(event)
    const data = await event.request.formData()
    const result = await saasSubscribe(ownerIdOf(event), {
      saas_plan_id: data.get('saas_plan_id'),
      mp_subscription_id: data.get('mp_subscription_id'),
    })
    if (result.error) return fail(400, { error: result.error })
    return { message: 'Suscripción guardada.' }
  },
}
