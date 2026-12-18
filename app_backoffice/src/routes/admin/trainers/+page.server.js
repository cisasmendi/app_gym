import { fail } from '@sveltejs/kit'
import { requireRole } from '#lib/server/auth.js'
import {
  listTrainers, listTrainerAssignments, listSocios, createUser,
  assignTrainer, setTrainerAssignmentActive,
} from '#lib/server/gym.js'

export async function load (event) {
  requireRole(event, ['admin'])
  const [trainers, assignments, socios] = await Promise.all([
    listTrainers(),
    listTrainerAssignments(),
    listSocios(),
  ])
  return { trainers, assignments, socios }
}

export const actions = {
  create: async event => {
    const admin = requireRole(event, ['admin'])
    const data = await event.request.formData()
    const email = String(data.get('email') || '').trim().toLowerCase()
    if (!email || !/^\S+@\S+\.\S+$/.test(email)) return fail(400, { error: 'Email inválido.' })
    const password = String(data.get('password') || '')
    if (password.length < 8) return fail(400, { error: 'La contraseña debe tener al menos 8 caracteres.' })
    const created = await createUser({
      email,
      password,
      role: 'trainer',
      first_name: String(data.get('first_name') || '').trim(),
      last_name: String(data.get('last_name') || '').trim(),
      dni: String(data.get('dni') || '').trim() || null,
      phone: String(data.get('phone') || '').trim() || null,
      created_by: admin.id,
    })
    if (created.error) return fail(400, { error: created.error })
    return { message: 'Trainer creado.' }
  },

  assign: async event => {
    requireRole(event, ['admin'])
    const data = await event.request.formData()
    const result = await assignTrainer({
      trainer_user_id: Number(data.get('trainerUserId')),
      socio_user_id: Number(data.get('socioUserId')),
      active: true,
    })
    if (result.error) return fail(400, { error: result.error })
    return { message: 'Trainer asignado al socio.' }
  },

  toggle: async event => {
    requireRole(event, ['admin'])
    const data = await event.request.formData()
    const result = await setTrainerAssignmentActive({
      trainer_user_id: Number(data.get('trainerUserId')),
      socio_user_id: Number(data.get('socioUserId')),
      active: data.get('active') === '1',
    })
    if (result.error) return fail(400, { error: result.error })
    return { message: 'Asignación actualizada.' }
  },
}
