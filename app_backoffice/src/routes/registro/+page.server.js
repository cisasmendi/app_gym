import { fail, redirect } from '@sveltejs/kit'
import { createUser, getUserRow } from '#lib/server/gym.js'
import { createSession, setSessionCookie, homeFor } from '#lib/server/auth.js'

export function load ({ locals }) {
  if (locals.user) throw redirect(303, homeFor(locals.user.role))
  return {}
}

export const actions = {
  default: async event => {
    const data = await event.request.formData()
    const fields = {
      first_name: String(data.get('first_name') || '').trim(),
      last_name: String(data.get('last_name') || '').trim(),
      dni: String(data.get('dni') || '').trim(),
      birth_date: String(data.get('birth_date') || ''),
      phone: String(data.get('phone') || '').trim(),
      email: String(data.get('email') || '').trim().toLowerCase(),
      password: String(data.get('password') || ''),
      confirm: String(data.get('confirm') || ''),
    }
    const consent = data.get('consent') === 'on'

    const values = { ...fields, consent }
    const required = ['first_name', 'last_name', 'dni', 'email', 'password']
    for (const key of required) {
      if (!fields[key]) return fail(400, { ...values, error: 'Completá todos los campos obligatorios.' })
    }
    if (!/^\S+@\S+\.\S+$/.test(fields.email)) return fail(400, { ...values, error: 'Email inválido.' })
    if (fields.password.length < 8) return fail(400, { ...values, error: 'La contraseña debe tener al menos 8 caracteres.' })
    if (fields.password !== fields.confirm) return fail(400, { ...values, error: 'Las contraseñas no coinciden.' })
    if (!consent) return fail(400, { ...values, error: 'Tenés que aceptar el consentimiento de datos biométricos.' })

    const created = createUser({
      username: fields.email,
      email: fields.email,
      password: fields.password,
      role: 'socio',
      first_name: fields.first_name,
      last_name: fields.last_name,
      dni: fields.dni,
      birth_date: fields.birth_date || null,
      phone: fields.phone || null,
      status: 'pending_photos',
      consent_at: new Date().toISOString(),
      consent_version: 'v1',
    })
    if (created.error) return fail(400, { ...values, error: created.error })

    const user = getUserRow(created.user.id)
    let ip = null
    try { ip = event.getClientAddress() } catch { /* optional */ }
    const session = createSession(user.id, { ip, userAgent: event.request.headers.get('user-agent') })
    setSessionCookie(event, session)
    throw redirect(303, '/socio/perfil?welcome=1')
  },
}
