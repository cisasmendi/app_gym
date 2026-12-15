import { fail } from '@sveltejs/kit'
import { requireRole } from '#lib/server/auth.js'
import {
  listSocios, membershipSummary, listPlans,
  applyPlan, setUserActive, createUser,
} from '#lib/server/gym.js'

export async function load (event) {
  requireRole(event, ['admin'])
  const q = String(event.url.searchParams.get('q') || '').trim()
  const [socios, plans] = await Promise.all([
    listSocios(q),
    listPlans(),
  ])
  const enriched = await Promise.all(socios.slice(0, 200).map(async socio => ({
    ...socio,
    membership: await membershipSummary(socio.id),
    facePhotos: 0,
  })))
  return { q, socios: enriched, plans }
}

export const actions = {
  grant: async event => {
    const user = requireRole(event, ['admin'])
    const data = await event.request.formData()
    const method = data.get('method') === 'cash' ? 'other' : String(data.get('method') || 'other')
    const result = await applyPlan(Number(data.get('userId')), Number(data.get('planId')), {
      createdBy: user.id,
      method,
      status: 'approved',
    })
    if (result.error) return fail(400, { error: result.error })
    return { message: `Membresía renovada hasta ${result.endsOn}.` }
  },

  toggle: async event => {
    const user = requireRole(event, ['admin'])
    const data = await event.request.formData()
    const userId = Number(data.get('userId'))
    const me = event.locals.me
    if (me && userId === Number(me.userId)) return fail(400, { error: 'No podés desactivar tu propia cuenta.' })
    const result = await setUserActive(userId, data.get('active') === '1', user.id)
    if (result.error) return fail(400, { error: result.error })
    return { message: 'Estado del socio actualizado.' }
  },

  create: async event => {
    const user = requireRole(event, ['admin'])
    const data = await event.request.formData()
    const email = String(data.get('email') || '').trim().toLowerCase()
    if (!email || !/^\S+@\S+\.\S+$/.test(email)) return fail(400, { error: 'Email inválido.' })
    const created = await createUser({
      username: email,
      email,
      password: String(data.get('password') || ''),
      role: 'socio',
      first_name: String(data.get('first_name') || '').trim(),
      last_name: String(data.get('last_name') || '').trim(),
      dni: String(data.get('dni') || '').trim() || null,
      phone: String(data.get('phone') || '').trim() || null,
      birth_date: data.get('birth_date') || null,
      status: 'pending_photos',
      created_by: user.id,
    })
    if (created.error) return fail(400, { error: created.error })
    return { message: 'Socio creado. Debe cargar sus fotos al ingresar.' }
  },
}
