import { fail } from '@sveltejs/kit'
import { requireRole } from '#lib/server/auth.js'
import { listManagers, createUser, setUserActive } from '#lib/server/gym.js'

export async function load (event) {
  requireRole(event, ['admin'])
  return { managers: await listManagers() }
}

export const actions = {
  create: async event => {
    const admin = requireRole(event, ['admin'])
    const data = await event.request.formData()
    const username = String(data.get('username') || '').trim().toLowerCase()
    const email = String(data.get('email') || '').trim().toLowerCase()
    if (!username) return fail(400, { error: 'Usuario requerido.' })
    if (!email || !/^\S+@\S+\.\S+$/.test(email)) return fail(400, { error: 'Email inválido.' })
    const created = await createUser({
      username,
      email,
      password: String(data.get('password') || ''),
      role: 'manager',
      first_name: String(data.get('first_name') || '').trim(),
      last_name: String(data.get('last_name') || '').trim(),
      dni: String(data.get('dni') || '').trim() || null,
      phone: String(data.get('phone') || '').trim() || null,
      status: 'active',
      created_by: admin.id,
    })
    if (created.error) return fail(400, { error: created.error })
    return { message: 'Manager creado.' }
  },

  toggle: async event => {
    const admin = requireRole(event, ['admin'])
    const data = await event.request.formData()
    const userId = Number(data.get('userId'))
    const me = event.locals.me
    if (me && userId === Number(me.userId)) return fail(400, { error: 'No podés desactivar tu propia cuenta.' })
    const result = await setUserActive(userId, data.get('active') === '1', admin.id)
    if (result.error) return fail(400, { error: result.error })
    return { message: 'Estado del manager actualizado.' }
  },
}
