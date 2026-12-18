// Capa de dominio del backoffice. Todo va al backend Spring por HTTP vía
// apiFetch (sesión BFF en cookies httpOnly); no hay base local.
import { apiFetch } from './auth.js'
import { currentContext } from './api.js'

export const todayISO = () => new Date().toISOString().slice(0, 10)
export const isDate = value => typeof value === 'string' && /^\d{4}-\d{2}-\d{2}$/.test(value)

export function addDaysISO (iso, days) {
  const date = new Date(iso + 'T00:00:00Z')
  date.setUTCDate(date.getUTCDate() + days)
  return date.toISOString().slice(0, 10)
}

export function addMonthsISO (iso, months) {
  const date = new Date(iso + 'T00:00:00Z')
  const day = date.getUTCDate()
  date.setUTCDate(1)
  date.setUTCMonth(date.getUTCMonth() + months)
  const lastDay = new Date(Date.UTC(date.getUTCFullYear(), date.getUTCMonth() + 1, 0)).getUTCDate()
  date.setUTCDate(Math.min(day, lastDay))
  return date.toISOString().slice(0, 10)
}

const toCents = value => {
  let text = String(value ?? '').trim().replace(/[^\d.,-]/g, '')
  if (!text) return null
  if (text.includes(',') && text.includes('.')) {
    text = text.replaceAll('.', '').replace(',', '.')
  } else if (text.includes(',')) {
    text = text.replace(',', '.')
  } else if (/^\d{1,3}(\.\d{3})+$/.test(text)) {
    text = text.replaceAll('.', '')
  }
  const number = Number(text)
  return Number.isFinite(number) && number >= 0 ? Math.round(number * 100) : null
}
export { toCents }

// ---------------------------------------------------------------------------
// Cliente de API con contexto de request (sede seleccionada + tokens BFF)
// ---------------------------------------------------------------------------
function ctxError () {
  return { ok: false, status: 500, data: { message: 'Sin contexto de request.' } }
}

function gymApi (path, options = {}) {
  const ctx = currentContext()
  if (!ctx || !ctx.event) return Promise.resolve(ctxError())
  if (!ctx.gym) {
    return Promise.resolve({ ok: false, status: 400, data: { message: 'No hay una sede seleccionada.' } })
  }
  return apiFetch(ctx.event, `/gyms/${ctx.gym.gymId}${path}`, options)
}

function ownerApi (ownerId, path, options = {}) {
  const ctx = currentContext()
  if (!ctx || !ctx.event) return Promise.resolve(ctxError())
  const id = ownerId ?? (Array.isArray(ctx.event.locals.owners) ? ctx.event.locals.owners[0] : null)
  if (!id) {
    return Promise.resolve({ ok: false, status: 400, data: { message: 'No tenés gimnasios como owner.' } })
  }
  return apiFetch(ctx.event, `/owners/${id}${path}`, options)
}

function catalogApi (path, options = {}) {
  const ctx = currentContext()
  if (!ctx || !ctx.event) return Promise.resolve(ctxError())
  return apiFetch(ctx.event, `/catalog${path}`, options)
}

const errText = (res, fallback) => (res && res.data && res.data.message) || fallback

const mapPlan = plan => ({
  id: plan.id,
  name: plan.name,
  description: plan.description,
  price_cents: plan.priceCents,
  active: plan.active,
  created_at: plan.createdAt,
})

const mapUser = row => ({
  id: row.userId ?? row.id,
  username: row.email,
  email: row.email,
  role: String(row.role || '').toLowerCase(),
  first_name: row.firstName ?? row.first_name ?? null,
  last_name: row.lastName ?? row.last_name ?? null,
  dni: row.dni ?? null,
  birth_date: row.birthDate ?? row.birth_date ?? null,
  phone: row.phone ?? null,
  status: row.status ?? 'active',
  active: row.active !== undefined ? !!row.active : true,
  photo_path: null,
  created_at: row.createdAt ?? row.since ?? row.created_at ?? null,
})

const mapPayment = row => ({
  id: row.id,
  user_id: row.userId ?? row.user_id,
  first_name: row.firstName ?? row.first_name ?? null,
  last_name: row.lastName ?? row.last_name ?? null,
  username: row.email ?? null,
  dni: row.dni ?? null,
  amount_cents: row.amountCents ?? row.amount_cents ?? 0,
  method: row.method,
  status: row.status,
  provider: row.provider ?? null,
  provider_ref: row.providerRef ?? row.provider_ref ?? null,
  membership_id: row.membershipId ?? row.membership_id ?? null,
  plan_id: row.planId ?? row.plan_id ?? null,
  plan_name: row.planName ?? row.plan_name ?? null,
  shift_id: row.shiftId ?? row.shift_id ?? null,
  created_by: row.createdBy ?? row.created_by ?? null,
  manager_first: row.managerFirst ?? row.manager_first ?? null,
  manager_last: row.managerLast ?? row.manager_last ?? null,
  created_at: row.createdAt ?? row.created_at ?? null,
  voided_at: row.voidedAt ?? row.voided_at ?? null,
  void_reason: row.voidReason ?? row.void_reason ?? null,
})

// ---------------------------------------------------------------------------
// Usuarios
// ---------------------------------------------------------------------------
export async function createUser (data) {
  const role = data.role === 'manager' ? 'MANAGER' : data.role === 'socio' ? 'SOCIO' : String(data.role || 'SOCIO').toUpperCase()
  const res = await gymApi('/users', {
    method: 'POST',
    body: {
      email: data.email,
      password: data.password,
      firstName: data.first_name || null,
      lastName: data.last_name || null,
      phone: data.phone || null,
      dni: data.dni || null,
      birthDate: data.birth_date || null,
      role,
    },
  })
  if (!res.ok) return { error: errText(res, 'No se pudo crear el usuario.') }
  return { user: mapUser({ ...res.data, email: data.email, firstName: data.first_name, lastName: data.last_name, role }) }
}

export async function setUserActive (id, active, actorId = null) {
  const res = await gymApi(`/users/${id}/${active ? 'activate' : 'deactivate'}`, { method: 'POST' })
  if (!res.ok) return { error: errText(res, 'No se pudo actualizar el estado del usuario.') }
  return { ok: true }
}

export async function listSocios (query = '') {
  const q = String(query || '').trim()
  const res = await gymApi(`/users?role=SOCIO${q ? `&q=${encodeURIComponent(q)}` : ''}`)
  if (!res.ok) return []
  return (res.data.items || []).map(mapUser)
}

export async function listManagers () {
  const res = await gymApi('/users?role=MANAGER')
  if (!res.ok) return []
  return (res.data.items || []).map(mapUser)
}

export async function listTrainers () {
  const res = await gymApi('/users?role=TRAINER')
  if (!res.ok) return []
  return (res.data.items || []).map(mapUser)
}

export async function listTrainerAssignments () {
  const res = await gymApi('/trainer-assignments')
  if (!res.ok) return []
  return (res.data.items || []).map(row => ({
    id: row.id,
    trainer_user_id: row.trainerUserId,
    socio_user_id: row.socioUserId,
    trainer_name: row.trainerName,
    socio_name: row.socioName,
    active: row.active,
    since: row.since,
  }))
}

export async function assignTrainer ({ trainer_user_id, socio_user_id, active = true }) {
  if (!Number(trainer_user_id) || !Number(socio_user_id)) return { error: 'Elegí trainer y socio.' }
  const res = await gymApi('/trainer-assignments', {
    method: 'POST',
    body: {
      trainerUserId: Number(trainer_user_id),
      socioUserId: Number(socio_user_id),
      active: active !== false,
    },
  })
  if (!res.ok) return { error: errText(res, 'No se pudo guardar la asignación.') }
  return { ok: true }
}

export async function setTrainerAssignmentActive (assignment, active) {
  return assignTrainer({
    trainer_user_id: assignment.trainer_user_id,
    socio_user_id: assignment.socio_user_id,
    active,
  })
}

// ---------------------------------------------------------------------------
// Planes
// ---------------------------------------------------------------------------
export async function listPlans (includeInactive = false) {
  const res = await gymApi(`/plans${includeInactive ? '?includeInactive=true' : ''}`)
  if (!res.ok) return []
  return (res.data.items || []).map(mapPlan)
}

export async function savePlan (data, actorId = null) {
  const name = String(data.name || '').trim()
  const priceCents = toCents(data.price)
  if (!name) return { error: 'El nombre del plan es obligatorio.' }
  if (priceCents == null) return { error: 'Precio inválido.' }
  if (data.id) {
    const res = await gymApi(`/plans/${data.id}`, {
      method: 'PATCH',
      body: { name, description: data.description || null, priceCents, active: !!data.active },
    })
    if (!res.ok) return { error: errText(res, 'No se pudo actualizar el plan.') }
    return { ok: true }
  }
  const res = await gymApi('/plans', {
    method: 'POST',
    body: { name, description: data.description || null, priceCents },
  })
  if (!res.ok) return { error: errText(res, 'No se pudo crear el plan.') }
  return { ok: true, id: res.data && res.data.id }
}

// ---------------------------------------------------------------------------
// Membresías y pagos
// ---------------------------------------------------------------------------
const STATE_LABEL = {
  none: 'Sin membresía',
  active: 'Activa',
  expiring: 'Por vencer',
  grace: 'En período de gracia',
  expired: 'Vencida',
}

export async function membershipSummary (userId) {
  const res = await gymApi(`/members/${userId}`)
  if (!res.ok || !res.data) {
    return { membership: null, code: 'none', label: STATE_LABEL.none, daysLeft: 0, canEnter: false }
  }
  const data = res.data
  const m = data.membership || null
  const code = data.state || 'none'
  return {
    membership: m
      ? {
          id: m.id,
          user_id: userId,
          plan_id: m.planId,
          plan_name: m.planName,
          starts_on: m.startsOn,
          ends_on: m.endsOn,
          status: m.status,
        }
      : null,
    code,
    label: STATE_LABEL[code] || STATE_LABEL.none,
    daysLeft: data.daysLeft ?? 0,
    canEnter: !!data.canEnter,
  }
}

export async function membershipHistory (userId, limit = 12) {
  const res = await gymApi(`/members/${userId}`)
  if (!res.ok || !res.data) return []
  return (res.data.history || []).slice(0, limit).map(row => ({
    id: row.id,
    plan_name: row.planName,
    starts_on: row.startsOn,
    ends_on: row.endsOn,
    status: row.status,
    created_at: row.createdAt,
  }))
}

export async function applyPlan (userId, planId, options = {}) {
  const res = await gymApi('/memberships', {
    method: 'POST',
    body: {
      userId,
      planId,
      amountCents: options.amountCents ?? null,
      method: options.method || 'cash',
      status: options.status || 'approved',
      shiftId: options.shiftId ?? null,
    },
  })
  const data = res.data || {}
  if (!res.ok) return { error: errText(res, 'No se pudo registrar el pago.') }
  if (data.pending) return { ok: true, ...data }
  return {
    ok: true,
    membershipId: data.membershipId,
    paymentId: data.paymentId,
    startsOn: data.startsOn,
    endsOn: data.endsOn,
    wasCreated: data.wasCreated,
  }
}

export async function voidPayment (id, actorId, reason) {
  if (!String(reason || '').trim()) return { error: 'El motivo de anulación es obligatorio.' }
  const res = await gymApi(`/payments/${id}/void`, { method: 'POST', body: { reason: String(reason).trim() } })
  if (!res.ok) return { error: errText(res, 'No se pudo anular el pago.') }
  return { ok: true }
}

export async function listPayments ({ userId = null, from = null, to = null, limit = 100 } = {}) {
  const qs = new URLSearchParams()
  if (userId != null) qs.set('userId', userId)
  if (from) qs.set('from', from)
  if (to) qs.set('to', to)
  qs.set('limit', limit)
  const res = await gymApi(`/payments?${qs.toString()}`)
  if (!res.ok) return []
  return (res.data.items || []).map(mapPayment)
}

export async function getPayment (id) {
  const items = await listPayments({ limit: 500 })
  return items.find(payment => Number(payment.id) === Number(id)) || null
}

// ---------------------------------------------------------------------------
// Acceso y asistencia
// ---------------------------------------------------------------------------
export async function checkIn (userId, { method = 'manual' } = {}) {
  const res = await gymApi('/access/scan', { method: 'POST', body: { userId, method } })
  if (!res.ok) return { error: errText(res, 'No se pudo registrar el ingreso.') }
  if (res.data && res.data.allowed === false) return { error: res.data.message || 'Ingreso denegado.' }
  return { ok: true }
}

export async function checkOut (userId, { method = 'manual' } = {}) {
  const res = await gymApi('/attendance/occupancy')
  if (!res.ok) return { error: errText(res, 'No se pudo consultar la ocupación.') }
  const person = (res.data.people || []).find(row => Number(row.userId) === Number(userId))
  if (!person) return { error: 'El socio no está dentro del gimnasio.' }
  const out = await gymApi(`/attendance/${person.attendanceId}/check-out`, { method: 'POST', body: { method } })
  if (!out.ok) return { error: errText(out, 'No se pudo registrar la salida.') }
  return { ok: true }
}

export async function occupancy () {
  const res = await gymApi('/attendance/occupancy')
  if (!res.ok) return []
  return (res.data.people || []).map(row => ({
    id: row.attendanceId,
    user_id: row.userId,
    first_name: row.firstName,
    last_name: row.lastName,
    username: null,
    photo_path: null,
    check_in_at: row.checkInAt,
    method_in: row.methodIn || 'manual',
  }))
}

export async function todayVisits (limit = 50) {
  const res = await gymApi(`/attendance/today?limit=${limit}`)
  if (!res.ok) return []
  return (res.data.items || []).map(row => ({
    id: row.id,
    user_id: row.userId,
    first_name: row.firstName,
    last_name: row.lastName,
    username: null,
    check_in_at: row.checkInAt,
    check_out_at: row.checkOutAt,
    method_in: row.methodIn,
    method_out: row.methodOut,
  }))
}

export async function recentAttempts (limit = 30) {
  const res = await gymApi(`/access/attempts?limit=${limit}`)
  if (!res.ok) return []
  return (res.data.items || []).map(row => ({
    id: row.id,
    user_id: row.userId,
    first_name: row.firstName,
    last_name: row.lastName,
    at: row.at,
    method: row.method,
    result: row.result,
    message: row.message,
  }))
}

// ---------------------------------------------------------------------------
// Caja
// ---------------------------------------------------------------------------
const mapShift = data => ({
  id: data.id,
  manager_id: data.managerId,
  opened_at: data.openedAt,
  opening_cents: data.openingCents,
  expected_cents: data.expectedCents,
  status: 'open',
  payments: (data.payments || []).map(mapPayment),
  byMethod: data.byMethod || {},
})

export async function currentShift (managerId = null) {
  const res = await gymApi('/cash-shifts/current')
  if (!res.ok || !res.data || !res.data.open) return null
  return mapShift(res.data)
}

export function shiftSummary (shift) {
  if (!shift) return null
  const payments = shift.payments || []
  const approved = payments.filter(payment => payment.status === 'approved')
  const byMethod = { cash: 0, card: 0, transfer: 0, other: 0, mercadopago: 0, ...(shift.byMethod || {}) }
  const cash = byMethod.cash || 0
  return {
    shift,
    payments,
    approved,
    byMethod,
    cash,
    expected: shift.opening_cents + cash,
  }
}

export async function openShift (managerId, openingCents) {
  const res = await gymApi('/cash-shifts/open', { method: 'POST', body: { openingCents } })
  if (!res.ok) return { error: errText(res, 'No se pudo abrir la caja.') }
  return { ok: true, id: res.data && res.data.id }
}

export async function closeShift (managerId, countedCents) {
  const shift = await currentShift(managerId)
  if (!shift) return { error: 'No hay un turno abierto.' }
  if (countedCents == null) return { error: 'Ingresá el efectivo contado.' }
  const res = await gymApi(`/cash-shifts/${shift.id}/close`, { method: 'POST', body: { countedCents } })
  if (!res.ok) return { error: errText(res, 'No se pudo cerrar la caja.') }
  return { ok: true, difference: res.data && res.data.differenceCents }
}

const mapShiftRow = row => ({
  id: row.id,
  manager_id: row.managerId,
  manager_name: row.managerName,
  opened_at: row.openedAt,
  closed_at: row.closedAt,
  opening_cents: row.openingCents,
  counted_cents: row.countedCents,
  expected_cents: row.expectedCents,
  difference_cents: row.differenceCents,
  status: row.status,
  notes: row.notes,
})

export async function listCashShifts ({ status = null, limit = 50 } = {}) {
  const qs = new URLSearchParams()
  if (status) qs.set('status', status)
  qs.set('limit', limit)
  const res = await gymApi(`/cash-shifts?${qs.toString()}`)
  if (!res.ok) return []
  return (res.data.items || []).map(mapShiftRow)
}

export async function correctCashShift (id, { counted_cents, reason }) {
  if (!String(reason || '').trim()) return { error: 'El motivo de la corrección es obligatorio.' }
  if (counted_cents == null) return { error: 'Ingresá el efectivo contado corregido.' }
  const res = await gymApi(`/cash-shifts/${id}/correct`, {
    method: 'POST',
    body: { countedCents: Number(counted_cents), reason: String(reason).trim() },
  })
  if (!res.ok) return { error: errText(res, 'No se pudo corregir el turno.') }
  return { ok: true, shift: mapShiftRow(res.data || {}) }
}

export async function chargeAtCashier ({ managerId, userId, planId, method }) {
  if (!['cash', 'card', 'transfer', 'other'].includes(method)) return { error: 'Medio de pago inválido.' }
  const shift = await currentShift(managerId)
  if (!shift) return { error: 'Abrí un turno de caja antes de registrar cobros.' }
  return applyPlan(userId, planId, { method, shiftId: shift.id, status: 'approved' })
}

// ---------------------------------------------------------------------------
// Gastos
// ---------------------------------------------------------------------------
export async function expenseCategories () {
  const res = await gymApi('/expense-categories')
  if (!res.ok) return []
  return (res.data.items || []).map(row => ({ id: row.id, name: row.name, active: row.active }))
}

export async function createCategory (name, actorId = null) {
  const clean = String(name || '').trim()
  if (!clean) return { error: 'Nombre requerido.' }
  const res = await gymApi('/expense-categories', { method: 'POST', body: { name: clean } })
  if (!res.ok) return { error: errText(res, 'No se pudo crear la categoría.') }
  return { ok: true }
}

export async function listExpenses ({ from = null, to = null, limit = 200 } = {}) {
  const qs = new URLSearchParams()
  if (from) qs.set('from', from)
  if (to) qs.set('to', to)
  qs.set('limit', limit)
  const res = await gymApi(`/expenses?${qs.toString()}`)
  if (!res.ok) return []
  return (res.data.items || []).map(row => ({
    id: row.id,
    category_id: row.categoryId,
    category_name: row.categoryName,
    description: row.description,
    amount_cents: row.amountCents,
    supplier: row.supplier,
    method: row.method,
    expense_date: row.expenseDate,
    invoice_asset_id: row.invoiceAssetId ?? null,
    invoice_path: row.invoiceAssetId ? `/api/media/${row.invoiceAssetId}` : null,
    recurring_id: row.recurringId,
    admin_first: row.adminFirst ?? null,
    admin_last: row.adminLast ?? null,
    created_by: row.createdBy ?? null,
    created_at: row.createdAt,
  }))
}

export async function createExpense (data, actorId = null) {
  const amountCents = toCents(data.amount)
  if (!String(data.description || '').trim()) return { error: 'Descripción requerida.' }
  if (amountCents == null || amountCents <= 0) return { error: 'Monto inválido.' }
  const res = await gymApi('/expenses', {
    method: 'POST',
    body: {
      categoryId: data.category_id || null,
      description: String(data.description).trim(),
      amountCents,
      supplier: data.supplier || null,
      method: data.method || null,
      expenseDate: isDate(data.expense_date) ? data.expense_date : todayISO(),
      invoiceAssetId: data.invoice_asset_id ? Number(data.invoice_asset_id) : null,
      recurringId: data.recurring_id || null,
    },
  })
  if (!res.ok) return { error: errText(res, 'No se pudo registrar el gasto.') }
  return { ok: true, id: res.data && res.data.id }
}

export async function listRecurringExpenses () {
  const res = await gymApi('/expenses/recurring')
  if (!res.ok) return []
  return (res.data.items || []).map(row => ({
    id: row.id,
    category_id: row.categoryId,
    category_name: row.categoryName,
    description: row.description,
    amount_cents: row.amountCents,
    supplier: row.supplier,
    method: row.method,
    day_of_month: row.dayOfMonth,
    active: row.active,
  }))
}

export async function createRecurringExpense (data, actorId = null) {
  const amountCents = toCents(data.amount)
  if (!String(data.description || '').trim()) return { error: 'Descripción requerida.' }
  if (amountCents == null || amountCents <= 0) return { error: 'Monto inválido.' }
  const res = await gymApi('/expenses/recurring', {
    method: 'POST',
    body: {
      categoryId: data.category_id || null,
      description: String(data.description).trim(),
      amountCents,
      supplier: data.supplier || null,
      method: data.method || null,
      dayOfMonth: Number(data.day_of_month) || 1,
    },
  })
  if (!res.ok) return { error: errText(res, 'No se pudo crear el gasto recurrente.') }
  return { ok: true }
}

export async function generateRecurringExpenses (actorId = null) {
  const res = await gymApi('/expenses/recurring/generate', { method: 'POST' })
  if (!res.ok) return { error: errText(res, 'No se pudieron generar los gastos recurrentes.') }
  return { ok: true, created: res.data ? res.data.created : 0 }
}

export async function pendingRecurringExpenses () {
  const res = await gymApi('/expenses/recurring/pending')
  if (!res.ok) return { month: null, items: [] }
  return {
    month: res.data.month || null,
    items: (res.data.items || []).map(row => ({
      id: row.id,
      category_id: row.categoryId,
      category_name: row.categoryName,
      description: row.description,
      amount_cents: row.amountCents,
      supplier: row.supplier,
      day_of_month: row.dayOfMonth,
    })),
  }
}

export async function expenseTotal ({ from = null, to = null } = {}) {
  const qs = new URLSearchParams()
  if (from) qs.set('from', from)
  if (to) qs.set('to', to)
  const res = await gymApi(`/reports/expenses?${qs.toString()}`)
  if (!res.ok) return 0
  return res.data.totalCents || 0
}

// ---------------------------------------------------------------------------
// Reportes / estadísticas
// ---------------------------------------------------------------------------
export async function incomeReport ({ from, to }) {
  const today = todayISO()
  const start = isDate(from) ? from : today.slice(0, 7) + '-01'
  const end = isDate(to) ? to : today
  const qs = new URLSearchParams({ from: start, to: end, limit: '500' })
  const res = await gymApi(`/payments?${qs.toString()}`)
  const rows = res.ok ? (res.data.items || []).map(mapPayment) : []
  const byMethod = { cash: 0, card: 0, transfer: 0, other: 0, mercadopago: 0 }
  const byManager = {}
  let approvedTotal = 0
  let voidedTotal = 0
  let pendingTotal = 0
  for (const row of rows) {
    if (row.status === 'voided') { voidedTotal += row.amount_cents; continue }
    if (row.status === 'pending') { pendingTotal += row.amount_cents; continue }
    if (row.status !== 'approved') continue
    approvedTotal += row.amount_cents
    byMethod[row.method] = (byMethod[row.method] || 0) + row.amount_cents
    const key = row.created_by ?? 'none'
    const label = row.created_by
      ? `${row.manager_first || ''} ${row.manager_last || ''}`.trim() || 'Usuario'
      : 'Sistema'
    if (!byManager[key]) byManager[key] = { label, total: 0, count: 0 }
    byManager[key].total += row.amount_cents
    byManager[key].count++
  }
  return { from: start, to: end, rows, byMethod, byManager, approvedTotal, voidedTotal, pendingTotal }
}

export async function dashboardStats () {
  const res = await gymApi('/reports/dashboard')
  const d = (res.ok && res.data) ? res.data : {}
  const monthIncome = d.monthIncomeCents || 0
  const monthExpenses = d.monthExpensesCents || 0
  return {
    socios: d.socios || 0,
    newThisMonth: d.newThisMonth || 0,
    activeMembers: d.activeMemberships || 0,
    expiring: d.expiringSoon || 0,
    expired: d.expired || 0,
    inside: d.inside || 0,
    todayIncome: d.todayIncomeCents || 0,
    monthIncome,
    monthExpenses,
    monthNet: monthIncome - monthExpenses,
    todayVisitsCount: d.todayVisitsCount || 0,
    yesterdayVisits: d.yesterdayVisits || 0,
    byPlan: d.byPlan || [],
    last7: d.last7 || [],
    peakHour: d.peakHour ?? null,
    churnedThisMonth: d.churnedThisMonth || 0,
    byWeekday: d.byWeekday || [],
    byHourSlot: d.byHourSlot || [],
    prevMonthIncome: d.prevMonthIncomeCents || 0,
    prevMonthExpenses: d.prevMonthExpensesCents || 0,
    prevMonthNet: d.prevMonthNetCents || 0,
    today: d.date || todayISO(),
    month: (d.date || todayISO()).slice(0, 7),
  }
}

// ---------------------------------------------------------------------------
// Catálogo global (backend /api/v1/catalog)
// ---------------------------------------------------------------------------
const catalogCache = new Map()

function once (key, fn) {
  if (!catalogCache.has(key)) {
    const promise = fn().catch(error => { catalogCache.delete(key); throw error })
    catalogCache.set(key, promise)
  }
  return catalogCache.get(key)
}

const parseJson = (text, fallback) => {
  if (text == null) return fallback
  if (typeof text !== 'string') return text
  try { return JSON.parse(text) } catch { return fallback }
}

export function getCatalogue () {
  return once('catalogue', async () => {
    const rows = []
    for (let page = 0; page < 50; page++) {
      const res = await catalogApi(`/exercises?lang=en&size=500&page=${page}`)
      if (!res.ok) break
      const items = (res.data && res.data.items) || []
      rows.push(...items)
      if (items.length < 500) break
    }
    return rows.map(row => ({
      id: row.id,
      n: row.name,
      bp: row.bodyPart,
      eq: row.equipment,
      tg: row.target,
      mg: row.mg,
      sm: parseJson(row.sm, []),
      img: null,
      gif: null,
      cat: row.category,
      ...(row.mk != null ? { mk: row.mk } : {}),
      ...(row.nd != null ? { nd: parseJson(row.nd, []) } : {}),
      ...(row.ds ? { ds: true } : {}),
      ...(row.primaries ? { primaries: parseJson(row.primaries, []) } : {}),
      ...(row.secondaries ? { secondaries: parseJson(row.secondaries, []) } : {}),
    }))
  })
}

export function getAliases () {
  return once('aliases', async () => {
    const res = await catalogApi('/aliases')
    const out = {}
    if (res.ok && Array.isArray(res.data)) {
      for (const row of res.data) out[row.drawingId] = row.exerciseId
    }
    return out
  })
}

function langData (lang) {
  return once(`lang-data:${lang}`, async () => {
    const res = await catalogApi(`/lang/${encodeURIComponent(lang)}`)
    return (res.ok && res.data) ? res.data : { lang, dict: {}, items: [] }
  })
}

export function getLangPacks (lang) {
  if (lang === 'en') return Promise.resolve({ lang, dict: {}, instr: {}, names: {} })
  return langData(lang).then(data => {
    const dict = data.dict || {}
    const instr = {}
    const names = {}
    for (const row of data.items || []) {
      if (row.name) names[row.id] = row.name
      const steps = Array.isArray(row.instructions)
        ? row.instructions
        : (row.instructions ? [String(row.instructions)] : [])
      if (steps.length) instr[row.id] = steps
    }
    return { lang, dict, instr, names }
  })
}

export function getDetails (lang) {
  return once(`details:${lang}`, async () => {
    const enData = await langData('en')
    const enInstr = {}
    const enDesc = {}
    for (const row of enData.items || []) {
      if (row.description) enDesc[row.id] = row.description
      const steps = Array.isArray(row.instructions)
        ? row.instructions
        : (row.instructions ? [String(row.instructions)] : [])
      if (steps.length) enInstr[row.id] = steps
    }
    const descs = {}
    if (lang !== 'en') {
      const curData = await langData(lang)
      for (const row of curData.items || []) {
        if (row.description) descs[row.id] = row.description
      }
    }
    return { enInstr, enDesc, descs }
  })
}

// ---------------------------------------------------------------------------
// Owner: sedes, Mercado Pago y suscripción SaaS
// ---------------------------------------------------------------------------
export async function ownerGyms (ownerId = null) {
  const res = await ownerApi(ownerId, '/gyms')
  if (!res.ok) return []
  return (res.data && res.data.items) || []
}

export async function createGym (ownerId, data) {
  const name = String(data.name || '').trim()
  const slug = String(data.slug || '').trim()
  if (!name || !slug) return { error: 'Nombre y slug son obligatorios.' }
  const res = await ownerApi(ownerId, '/gyms', {
    method: 'POST',
    body: {
      name,
      slug,
      timezone: data.timezone || null,
      currency: data.currency || null,
      graceDays: data.grace_days != null && data.grace_days !== '' ? Number(data.grace_days) : null,
      address: data.address || null,
    },
  })
  if (!res.ok) return { error: errText(res, 'No se pudo crear la sede.') }
  return { ok: true, gym: res.data }
}

export async function ownerSummary (ownerId = null) {
  const res = await ownerApi(ownerId, '/summary')
  if (!res.ok || !res.data) return null
  return res.data
}

export async function mpStatus (ownerId = null) {
  const res = await ownerApi(ownerId, '/mercadopago')
  if (!res.ok || !res.data) return { connected: false }
  return res.data
}

export async function mpConnectUrl (ownerId = null) {
  const res = await ownerApi(ownerId, '/mercadopago/connect-url')
  if (!res.ok || !res.data || !res.data.url) {
    return { error: errText(res, 'Mercado Pago OAuth no está configurado en el backend.') }
  }
  return { url: res.data.url, state: res.data.state }
}

export async function completeMpOAuth (ownerId, code, state) {
  if (!String(code || '').trim() || !String(state || '').trim()) {
    return { error: 'Faltan code y state del callback de Mercado Pago.' }
  }
  const res = await ownerApi(ownerId, '/mercadopago/oauth/callback', {
    method: 'POST',
    body: { code: String(code).trim(), state: String(state).trim() },
  })
  if (!res.ok) return { error: errText(res, 'No se pudo completar la conexión con Mercado Pago.') }
  return { ok: true }
}

export async function connectMp (ownerId, data) {
  if (!String(data.access_token || '').trim()) return { error: 'El access token es obligatorio.' }
  const res = await ownerApi(ownerId, '/mercadopago', {
    method: 'PUT',
    body: {
      accessToken: String(data.access_token).trim(),
      refreshToken: data.refresh_token ? String(data.refresh_token).trim() : null,
      mpUserId: data.mp_user_id || null,
      liveMode: data.live_mode === 'on' || data.live_mode === true,
    },
  })
  if (!res.ok) return { error: errText(res, 'No se pudo conectar Mercado Pago.') }
  return { ok: true }
}

export async function disconnectMp (ownerId = null) {
  const res = await ownerApi(ownerId, '/mercadopago', { method: 'DELETE' })
  if (!res.ok) return { error: errText(res, 'No se pudo desconectar Mercado Pago.') }
  return { ok: true }
}

export async function saasPlans () {
  const ctx = currentContext()
  if (!ctx || !ctx.event) return []
  const res = await apiFetch(ctx.event, '/saas/plans')
  if (!res.ok) return []
  return (res.data && res.data.items) || []
}

export async function saasSubscription (ownerId = null) {
  const res = await ownerApi(ownerId, '/subscription')
  if (!res.ok || !res.data) return { subscribed: false }
  return res.data
}

export async function saasSubscribe (ownerId, data) {
  const planId = Number(data.saas_plan_id)
  if (!planId) return { error: 'Elegí un plan SaaS.' }
  const res = await ownerApi(ownerId, '/subscription', {
    method: 'PUT',
    body: { saasPlanId: planId, mpSubscriptionId: data.mp_subscription_id || null },
  })
  if (!res.ok) return { error: errText(res, 'No se pudo guardar la suscripción.') }
  return { ok: true }
}

export async function saasPayments (ownerId = null) {
  const res = await ownerApi(ownerId, '/saas-payments')
  if (!res.ok) return []
  return (res.data && res.data.items) || []
}

// ---------------------------------------------------------------------------
// Inventario de ejercicios de la sede y media
// ---------------------------------------------------------------------------
const mapGymExercise = row => ({
  id: row.id,
  catalog_exercise_id: row.catalogExerciseId,
  name: row.name,
  machine_name: row.machineName,
  available: !!row.available,
  notes: row.notes,
  photo_asset_id: row.photoAssetId,
  video_asset_id: row.videoAssetId,
  thumb_asset_id: row.thumbAssetId,
  body_part: row.bodyPart,
  target: row.target,
  equipment: row.equipment,
  created_at: row.createdAt,
  updated_at: row.updatedAt,
})

export async function listGymExercises ({ q = '', available = null } = {}) {
  const qs = new URLSearchParams()
  if (q) qs.set('q', q)
  if (available != null) qs.set('available', available ? 'true' : 'false')
  const suffix = qs.toString() ? `?${qs.toString()}` : ''
  const res = await gymApi(`/exercises${suffix}`)
  if (!res.ok) return []
  return ((res.data && res.data.items) || []).map(mapGymExercise)
}

export async function createGymExercise (data) {
  const catalogExerciseId = data.catalog_exercise_id ? String(data.catalog_exercise_id).trim() : null
  const name = data.name ? String(data.name).trim() : null
  if (!catalogExerciseId && !name) return { error: 'Elegí un ejercicio del catálogo o escribí un nombre.' }
  const res = await gymApi('/exercises', {
    method: 'POST',
    body: {
      catalogExerciseId,
      name: catalogExerciseId ? null : name,
      machineName: data.machine_name ? String(data.machine_name).trim() : null,
      available: data.available !== false && data.available !== '0' && data.available !== 'off',
      notes: data.notes ? String(data.notes).trim() : null,
      photoAssetId: data.photo_asset_id ? Number(data.photo_asset_id) : null,
      videoAssetId: data.video_asset_id ? Number(data.video_asset_id) : null,
    },
  })
  if (!res.ok) return { error: errText(res, 'No se pudo agregar el ejercicio.') }
  return { ok: true, exercise: mapGymExercise(res.data) }
}

export async function updateGymExercise (id, data) {
  const res = await gymApi(`/exercises/${id}`, {
    method: 'PUT',
    body: {
      machineName: data.machine_name !== undefined ? (String(data.machine_name).trim() || null) : null,
      available: data.available !== undefined ? (data.available === true || data.available === '1' || data.available === 'on') : null,
      notes: data.notes !== undefined ? (String(data.notes).trim() || null) : null,
      photoAssetId: data.photo_asset_id ? Number(data.photo_asset_id) : null,
      videoAssetId: data.video_asset_id ? Number(data.video_asset_id) : null,
    },
  })
  if (!res.ok) return { error: errText(res, 'No se pudo actualizar el ejercicio.') }
  return { ok: true, exercise: mapGymExercise(res.data) }
}

export async function deleteGymExercise (id) {
  const res = await gymApi(`/exercises/${id}`, { method: 'DELETE' })
  if (!res.ok) return { error: errText(res, 'No se pudo eliminar el ejercicio.') }
  return { ok: true }
}

export async function uploadGymMedia (file, kind = 'photo') {
  if (!file || typeof file === 'string' || !file.size) return { error: 'Archivo requerido.' }
  const form = new FormData()
  form.set('file', file, file.name || (kind === 'video' ? 'video.mp4' : 'photo.jpg'))
  const res = await gymApi(`/media?kind=${encodeURIComponent(kind)}`, { method: 'POST', body: form })
  if (!res.ok) return { error: errText(res, 'No se pudo subir el archivo.') }
  return { ok: true, id: res.data && res.data.id, mime: res.data && res.data.mime }
}

export async function createMercadoPagoPayment (userId, planId) {
  const res = await gymApi('/memberships', {
    method: 'POST',
    body: { userId, planId, method: 'mercadopago', status: 'pending' },
  })
  if (!res.ok) return { error: errText(res, 'No se pudo iniciar el pago con Mercado Pago.') }
  return {
    ok: true,
    paymentId: res.data && res.data.paymentId,
    message: 'Pago con Mercado Pago creado en estado pendiente. La acreditación llega por webhook.',
  }
}
