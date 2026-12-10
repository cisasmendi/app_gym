// Gym management domain layer: memberships, payments, attendance, cash shifts,
// expenses, reports and statistics. All of it runs on the server.
import { getDb } from './db.js'
import { audit, hashPassword, publicUser } from './auth.js'

const nowISO = () => new Date().toISOString()
export const todayISO = () => nowISO().slice(0, 10)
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
    // "1.500" / "15.000" written with thousands separators.
    text = text.replaceAll('.', '')
  }
  const number = Number(text)
  return Number.isFinite(number) && number >= 0 ? Math.round(number * 100) : null
}
export { toCents }

// ---------------------------------------------------------------------------
// Settings
// ---------------------------------------------------------------------------
export function getSetting (key, fallback = null) {
  const row = getDb().prepare('SELECT value FROM settings WHERE key = ?').get(key)
  return row ? row.value : fallback
}

export function setSetting (key, value) {
  getDb().prepare('INSERT INTO settings (key, value) VALUES (?, ?) ON CONFLICT(key) DO UPDATE SET value = excluded.value')
    .run(key, String(value))
}

export function getSettings () {
  const out = {}
  for (const row of getDb().prepare('SELECT key, value FROM settings').all()) out[row.key] = row.value
  return out
}

export const graceDays = () => Number(getSetting('grace_days', '3')) || 0

// ---------------------------------------------------------------------------
// Users
// ---------------------------------------------------------------------------
export function createUser (data) {
  const db = getDb()
  const username = String(data.username || data.email || '').trim().toLowerCase()
  const email = data.email ? String(data.email).trim().toLowerCase() : null
  if (!username) return { error: 'Usuario requerido.' }
  if (!data.password || String(data.password).length < 8) return { error: 'La contraseña debe tener al menos 8 caracteres.' }
  try {
    const result = db.prepare(`
      INSERT INTO users
        (username, email, password_hash, role, first_name, last_name, dni, birth_date, phone,
         status, active, consent_at, consent_version, created_at)
      VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 1, ?, ?, ?)
    `).run(
      username,
      email,
      hashPassword(data.password),
      data.role || 'socio',
      data.first_name || null,
      data.last_name || null,
      data.dni ? String(data.dni).trim() : null,
      data.birth_date || null,
      data.phone || null,
      data.status || 'active',
      data.consent_at || null,
      data.consent_version || null,
      nowISO(),
    )
    const id = Number(result.lastInsertRowid)
    audit(data.created_by ?? null, 'user.create', 'user', id, { role: data.role || 'socio' })
    return { user: getUserRow(id) }
  } catch (error) {
    if (String(error.message).includes('users.email')) return { error: 'Ese email ya está registrado.' }
    if (String(error.message).includes('users.dni')) return { error: 'Ese DNI ya está registrado.' }
    if (String(error.message).includes('users.username')) return { error: 'Ese usuario ya existe.' }
    return { error: 'No se pudo crear el usuario.' }
  }
}

export function getUserRow (id) {
  return getDb().prepare('SELECT * FROM users WHERE id = ?').get(id) || null
}

export function setUserActive (id, active, actorId = null) {
  getDb().prepare('UPDATE users SET active = ?, status = ? WHERE id = ?')
    .run(active ? 1 : 0, active ? 'active' : 'inactive', id)
  audit(actorId, active ? 'user.activate' : 'user.deactivate', 'user', id)
}

export function listSocios (query = '') {
  const q = `%${String(query || '').trim().toLowerCase()}%`
  return getDb().prepare(`
    SELECT * FROM users
     WHERE role = 'socio'
       AND (? = '%%' OR lower(username) LIKE ? OR lower(email) LIKE ?
            OR lower(first_name) LIKE ? OR lower(last_name) LIKE ? OR dni LIKE ?)
     ORDER BY last_name COLLATE NOCASE, first_name COLLATE NOCASE, username
  `).all(q, q, q, q, q, q).map(publicUser)
}

export function listManagers () {
  return getDb().prepare("SELECT * FROM users WHERE role = 'manager' ORDER BY last_name, first_name").all().map(publicUser)
}

export function socioCount () {
  return getDb().prepare("SELECT COUNT(*) AS n FROM users WHERE role = 'socio'").get().n
}

// ---------------------------------------------------------------------------
// Plans
// ---------------------------------------------------------------------------
export function listPlans (includeInactive = false) {
  const where = includeInactive ? '' : 'WHERE active = 1'
  return getDb().prepare(`SELECT * FROM plans ${where} ORDER BY price_cents, name`).all()
}

export function getPlan (id) {
  return getDb().prepare('SELECT * FROM plans WHERE id = ?').get(id) || null
}

export function savePlan (data, actorId = null) {
  const db = getDb()
  const name = String(data.name || '').trim()
  const price = toCents(data.price)
  if (!name) return { error: 'El nombre del plan es obligatorio.' }
  if (price == null) return { error: 'Precio inválido.' }
  if (data.id) {
    db.prepare('UPDATE plans SET name = ?, description = ?, price_cents = ?, active = ? WHERE id = ?')
      .run(name, data.description || null, price, data.active ? 1 : 0, data.id)
    audit(actorId, 'plan.update', 'plan', data.id, { name, price })
    return { ok: true }
  }
  const result = db.prepare('INSERT INTO plans (name, description, price_cents, active, created_at) VALUES (?, ?, ?, 1, ?)')
    .run(name, data.description || null, price, nowISO())
  const id = Number(result.lastInsertRowid)
  audit(actorId, 'plan.create', 'plan', id, { name, price })
  return { ok: true, id }
}

// ---------------------------------------------------------------------------
// Memberships
// ---------------------------------------------------------------------------
export function currentMembership (userId) {
  return getDb().prepare(`
    SELECT m.*, p.name AS plan_name, p.price_cents AS plan_price
      FROM memberships m
      JOIN plans p ON p.id = m.plan_id
     WHERE m.user_id = ? AND m.status = 'active'
     ORDER BY m.ends_on DESC
     LIMIT 1
  `).get(userId) || null
}

export function membershipState (membership, grace = graceDays()) {
  if (!membership) {
    return { code: 'none', label: 'Sin membresía', daysLeft: 0, canEnter: false }
  }
  const today = todayISO()
  const daysLeft = Math.round(
    (Date.parse(membership.ends_on + 'T00:00:00Z') - Date.parse(today + 'T00:00:00Z')) / 86400000
  )
  if (daysLeft < 0) {
    if (daysLeft + grace >= 0) {
      return { code: 'grace', label: 'En período de gracia', daysLeft, canEnter: true }
    }
    return { code: 'expired', label: 'Vencida', daysLeft, canEnter: false }
  }
  if (daysLeft <= 7) return { code: 'expiring', label: 'Por vencer', daysLeft, canEnter: true }
  return { code: 'active', label: 'Activa', daysLeft, canEnter: true }
}

export function membershipSummary (userId) {
  const membership = currentMembership(userId)
  return { membership, ...membershipState(membership) }
}

export function membershipHistory (userId, limit = 12) {
  return getDb().prepare(`
    SELECT m.*, p.name AS plan_name
      FROM memberships m JOIN plans p ON p.id = m.plan_id
     WHERE m.user_id = ?
     ORDER BY m.created_at DESC
     LIMIT ?
  `).all(userId, limit)
}

/**
 * Extend or create a membership and record the payment. Renewing before expiry
 * stacks the new month on top of the remaining days (business rule 2).
 */
export function applyPlan (userId, planId, options = {}) {
  const db = getDb()
  const plan = getPlan(planId)
  if (!plan) return { error: 'Plan inválido.' }
  const user = getUserRow(userId)
  if (!user || user.role !== 'socio') return { error: 'Socio inválido.' }

  const current = currentMembership(userId)
  const today = todayISO()
  const renewing = !!(current && current.ends_on >= today)
  const startsOn = renewing ? current.starts_on : today
  const endsOn = addMonthsISO(renewing ? current.ends_on : today, 1)
  const amount = options.amountCents ?? plan.price_cents
  const method = options.method || 'cash'
  const status = options.status || 'approved'
  const createdAt = options.createdAt || nowISO()

  db.exec('BEGIN')
  try {
    let membershipId
    let wasCreated = 0
    if (current) {
      db.prepare('UPDATE memberships SET plan_id = ?, ends_on = ?, status = ? WHERE id = ?')
        .run(planId, endsOn, 'active', current.id)
      membershipId = current.id
    } else {
      const result = db.prepare('INSERT INTO memberships (user_id, plan_id, starts_on, ends_on, status, created_at) VALUES (?, ?, ?, ?, ?, ?)')
        .run(userId, planId, startsOn, endsOn, 'active', createdAt)
      membershipId = Number(result.lastInsertRowid)
      wasCreated = 1
    }
    const payment = db.prepare(`
      INSERT INTO payments
        (user_id, membership_id, plan_id, amount_cents, method, status, provider, provider_ref,
         shift_id, created_by, created_at, membership_prev_ends, membership_was_created)
      VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
    `).run(
      userId, membershipId, planId, amount, method, status,
      options.provider || null, options.providerRef || null,
      options.shiftId || null, options.createdBy || null, createdAt,
      renewing ? current.ends_on : null, wasCreated,
    )
    db.exec('COMMIT')
    const paymentId = Number(payment.lastInsertRowid)
    audit(options.createdBy ?? null, 'payment.approve', 'payment', paymentId, {
      userId, planId, amount, method, endsOn,
    })
    return { ok: true, membershipId, paymentId, startsOn, endsOn, wasCreated }
  } catch (error) {
    db.exec('ROLLBACK')
    return { error: 'No se pudo registrar el pago: ' + error.message }
  }
}

export function getPayment (id) {
  return getDb().prepare(`
    SELECT p.*, u.first_name, u.last_name, u.username, pl.name AS plan_name
      FROM payments p
      JOIN users u ON u.id = p.user_id
      LEFT JOIN plans pl ON pl.id = p.plan_id
     WHERE p.id = ?
  `).get(id) || null
}

export function voidPayment (id, actorId, reason) {
  const db = getDb()
  const payment = getPayment(id)
  if (!payment) return { error: 'Pago inexistente.' }
  if (payment.status !== 'approved') return { error: 'Solo se pueden anular pagos aprobados.' }
  if (!String(reason || '').trim()) return { error: 'El motivo de anulación es obligatorio.' }

  db.exec('BEGIN')
  try {
    db.prepare('UPDATE payments SET status = ?, voided_at = ?, voided_by = ?, void_reason = ? WHERE id = ?')
      .run('voided', nowISO(), actorId, String(reason).trim(), id)
    if (payment.membership_id) {
      if (payment.membership_was_created) {
        db.prepare("UPDATE memberships SET status = 'voided' WHERE id = ?").run(payment.membership_id)
      } else if (payment.membership_prev_ends) {
        db.prepare("UPDATE memberships SET ends_on = ?, status = 'active' WHERE id = ?")
          .run(payment.membership_prev_ends, payment.membership_id)
      }
    }
    db.exec('COMMIT')
  } catch (error) {
    db.exec('ROLLBACK')
    return { error: 'No se pudo anular el pago.' }
  }
  audit(actorId, 'payment.void', 'payment', id, { reason })
  return { ok: true }
}

/** Mercado Pago stub: create a pending payment and leave the membership untouched. */
export function createMercadoPagoPayment (userId, planId) {
  const plan = getPlan(planId)
  if (!plan || !plan.active) return { error: 'Plan inválido.' }
  const result = getDb().prepare(`
    INSERT INTO payments
      (user_id, membership_id, plan_id, amount_cents, method, status, provider, created_at)
    VALUES (?, NULL, ?, ?, 'mercadopago', 'pending', 'mercadopago', ?)
  `).run(userId, planId, plan.price_cents, nowISO())
  audit(userId, 'payment.pending', 'payment', Number(result.lastInsertRowid), { provider: 'mercadopago', planId })
  return {
    ok: true,
    paymentId: Number(result.lastInsertRowid),
    message: 'Pago con Mercado Pago creado en estado pendiente. La integración real queda para la próxima etapa.',
  }
}

export function listPayments ({ userId = null, from = null, to = null, limit = 100 } = {}) {
  const filters = []
  const params = []
  if (userId != null) { filters.push('p.user_id = ?'); params.push(userId) }
  if (from) { filters.push('p.created_at >= ?'); params.push(from) }
  if (to) { filters.push('p.created_at <= ?'); params.push(to + 'T23:59:59.999Z') }
  const where = filters.length ? 'WHERE ' + filters.join(' AND ') : ''
  return getDb().prepare(`
    SELECT p.*, u.first_name, u.last_name, u.username, u.dni,
           pl.name AS plan_name,
           m.first_name AS manager_first, m.last_name AS manager_last
      FROM payments p
      JOIN users u ON u.id = p.user_id
      LEFT JOIN plans pl ON pl.id = p.plan_id
      LEFT JOIN users m ON m.id = p.created_by
      ${where}
     ORDER BY p.created_at DESC
     LIMIT ?
  `).all(...params, limit)
}

// ---------------------------------------------------------------------------
// Attendance / access
// ---------------------------------------------------------------------------
export function openVisit (userId) {
  return getDb().prepare(
    'SELECT * FROM attendance WHERE user_id = ? AND check_out_at IS NULL ORDER BY check_in_at DESC LIMIT 1'
  ).get(userId) || null
}

export function checkIn (userId, { method = 'manual', authorizedBy = null } = {}) {
  const db = getDb()
  const user = getUserRow(userId)
  if (!user || user.role !== 'socio' || !user.active) {
    db.prepare('INSERT INTO access_attempts (user_id, at, method, result, message, authorized_by) VALUES (?, ?, ?, ?, ?, ?)')
      .run(userId || null, nowISO(), method, 'denied', 'Cuenta inactiva', authorizedBy)
    return { error: 'Ingreso denegado: la cuenta del socio está inactiva.' }
  }
  const summary = membershipSummary(userId)
  if (!summary.canEnter) {
    db.prepare('INSERT INTO access_attempts (user_id, at, method, result, message, authorized_by) VALUES (?, ?, ?, ?, ?, ?)')
      .run(userId, nowISO(), method, 'denied', summary.label, authorizedBy)
    return { error: `Ingreso denegado: ${summary.label.toLowerCase()}.` }
  }
  if (openVisit(userId)) {
    return { error: 'El socio ya tiene un ingreso abierto.' }
  }
  const at = nowISO()
  const result = db.prepare(`
    INSERT INTO attendance (user_id, check_in_at, method_in, authorized_by, created_at)
    VALUES (?, ?, ?, ?, ?)
  `).run(userId, at, method, authorizedBy, at)
  db.prepare('INSERT INTO access_attempts (user_id, at, method, result, message, authorized_by) VALUES (?, ?, ?, ?, ?, ?)')
    .run(userId, at, method, 'allowed', null, authorizedBy)
  audit(authorizedBy, 'access.in', 'attendance', Number(result.lastInsertRowid), { userId, method })
  return { ok: true, attendanceId: Number(result.lastInsertRowid) }
}

export function checkOut (userId, { method = 'manual', authorizedBy = null } = {}) {
  const visit = openVisit(userId)
  if (!visit) return { error: 'El socio no está dentro del gimnasio.' }
  const at = nowISO()
  getDb().prepare('UPDATE attendance SET check_out_at = ?, method_out = ? WHERE id = ?').run(at, method, visit.id)
  audit(authorizedBy, 'access.out', 'attendance', visit.id, { userId, method })
  return { ok: true }
}

export function occupancy () {
  return getDb().prepare(`
    SELECT a.id, a.check_in_at, a.method_in, a.user_id,
           u.first_name, u.last_name, u.username, u.photo_path
      FROM attendance a
      JOIN users u ON u.id = a.user_id
     WHERE a.check_out_at IS NULL
     ORDER BY a.check_in_at DESC
  `).all()
}

export function todayVisits (limit = 50) {
  return getDb().prepare(`
    SELECT a.*, u.first_name, u.last_name, u.username
      FROM attendance a JOIN users u ON u.id = a.user_id
     WHERE a.check_in_at >= ?
     ORDER BY a.check_in_at DESC
     LIMIT ?
  `).all(todayISO(), limit)
}

export function attendanceForUser (userId, { from = null, to = null, limit = 200 } = {}) {
  const filters = ['user_id = ?']
  const params = [userId]
  if (from) { filters.push('check_in_at >= ?'); params.push(from) }
  if (to) { filters.push('check_in_at <= ?'); params.push(to + 'T23:59:59.999Z') }
  return getDb().prepare(`
    SELECT * FROM attendance WHERE ${filters.join(' AND ')}
     ORDER BY check_in_at DESC LIMIT ?
  `).all(...params, limit)
}

export function recentAttempts (limit = 30) {
  return getDb().prepare(`
    SELECT a.*, u.first_name, u.last_name, u.username
      FROM access_attempts a LEFT JOIN users u ON u.id = a.user_id
     ORDER BY a.at DESC LIMIT ?
  `).all(limit)
}

// ---------------------------------------------------------------------------
// Cash shifts (manager)
// ---------------------------------------------------------------------------
export function currentShift (managerId) {
  return getDb().prepare("SELECT * FROM cash_shifts WHERE manager_id = ? AND status = 'open' ORDER BY opened_at DESC LIMIT 1")
    .get(managerId) || null
}

export function openShift (managerId, openingCents) {
  if (currentShift(managerId)) return { error: 'Ya tenés un turno de caja abierto.' }
  const result = getDb().prepare(
    'INSERT INTO cash_shifts (manager_id, opened_at, opening_cents, status) VALUES (?, ?, ?, ?)'
  ).run(managerId, nowISO(), openingCents || 0, 'open')
  const id = Number(result.lastInsertRowid)
  audit(managerId, 'shift.open', 'cash_shift', id, { openingCents })
  return { ok: true, id }
}

export function shiftSummary (shift) {
  if (!shift) return null
  const payments = getDb().prepare(`
    SELECT p.*, u.first_name, u.last_name, u.username, u.dni, pl.name AS plan_name
      FROM payments p
      JOIN users u ON u.id = p.user_id
      LEFT JOIN plans pl ON pl.id = p.plan_id
     WHERE p.shift_id = ?
     ORDER BY p.created_at
  `).all(shift.id)
  const approved = payments.filter(payment => payment.status === 'approved')
  const byMethod = { cash: 0, card: 0, transfer: 0, other: 0, mercadopago: 0 }
  for (const payment of approved) byMethod[payment.method] = (byMethod[payment.method] || 0) + payment.amount_cents
  const cash = byMethod.cash || 0
  const expected = shift.opening_cents + cash
  return { shift, payments, approved, byMethod, cash, expected }
}

export function closeShift (managerId, countedCents) {
  const shift = currentShift(managerId)
  if (!shift) return { error: 'No hay un turno abierto.' }
  if (countedCents == null) return { error: 'Ingresá el efectivo contado.' }
  const summary = shiftSummary(shift)
  const difference = countedCents - summary.expected
  getDb().prepare(`
    UPDATE cash_shifts
       SET closed_at = ?, counted_cents = ?, expected_cents = ?, difference_cents = ?, status = 'closed'
     WHERE id = ?
  `).run(nowISO(), countedCents, summary.expected, difference, shift.id)
  audit(managerId, 'shift.close', 'cash_shift', shift.id, { countedCents, expected: summary.expected, difference })
  return { ok: true, difference }
}

export function chargeAtCashier ({ managerId, userId, planId, method }) {
  if (!['cash', 'card', 'transfer', 'other'].includes(method)) return { error: 'Medio de pago inválido.' }
  const shift = currentShift(managerId)
  if (!shift) return { error: 'Abrí un turno de caja antes de registrar cobros.' }
  const plan = getPlan(planId)
  if (!plan) return { error: 'Elegí un plan válido.' }
  return applyPlan(userId, planId, { createdBy: managerId, method, shiftId: shift.id, status: 'approved' })
}

// ---------------------------------------------------------------------------
// Expenses
// ---------------------------------------------------------------------------
export const expenseCategories = () =>
  getDb().prepare('SELECT * FROM expense_categories WHERE active = 1 ORDER BY name').all()

export function createCategory (name, actorId = null) {
  const clean = String(name || '').trim()
  if (!clean) return { error: 'Nombre requerido.' }
  try {
    const result = getDb().prepare('INSERT INTO expense_categories (name) VALUES (?)').run(clean)
    audit(actorId, 'expense_category.create', 'expense_category', Number(result.lastInsertRowid), { name: clean })
    return { ok: true }
  } catch {
    return { error: 'La categoría ya existe.' }
  }
}

export function listExpenses ({ from = null, to = null, limit = 200 } = {}) {
  const filters = []
  const params = []
  if (from) { filters.push('e.expense_date >= ?'); params.push(from) }
  if (to) { filters.push('e.expense_date <= ?'); params.push(to) }
  const where = filters.length ? 'WHERE ' + filters.join(' AND ') : ''
  return getDb().prepare(`
    SELECT e.*, c.name AS category_name, u.first_name AS admin_first, u.last_name AS admin_last
      FROM expenses e
      LEFT JOIN expense_categories c ON c.id = e.category_id
      LEFT JOIN users u ON u.id = e.created_by
      ${where}
     ORDER BY e.expense_date DESC, e.id DESC
     LIMIT ?
  `).all(...params, limit)
}

export function createExpense (data, actorId = null) {
  const amount = toCents(data.amount)
  if (!String(data.description || '').trim()) return { error: 'Descripción requerida.' }
  if (amount == null) return { error: 'Monto inválido.' }
  const result = getDb().prepare(`
    INSERT INTO expenses
      (category_id, description, amount_cents, supplier, method, expense_date, invoice_path, recurring_id, created_by, created_at)
    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
  `).run(
    data.category_id || null,
    String(data.description).trim(),
    amount,
    data.supplier || null,
    data.method || null,
    isDate(data.expense_date) ? data.expense_date : todayISO(),
    data.invoice_path || null,
    data.recurring_id || null,
    actorId,
    nowISO(),
  )
  const id = Number(result.lastInsertRowid)
  audit(actorId, 'expense.create', 'expense', id, { amount })
  return { ok: true, id }
}

export function listRecurringExpenses () {
  return getDb().prepare(`
    SELECT r.*, c.name AS category_name
      FROM recurring_expenses r LEFT JOIN expense_categories c ON c.id = r.category_id
     WHERE r.active = 1 ORDER BY r.day_of_month, r.description
  `).all()
}

export function createRecurringExpense (data, actorId = null) {
  const amount = toCents(data.amount)
  if (!String(data.description || '').trim()) return { error: 'Descripción requerida.' }
  if (amount == null) return { error: 'Monto inválido.' }
  const result = getDb().prepare(`
    INSERT INTO recurring_expenses
      (category_id, description, amount_cents, supplier, method, day_of_month, active, created_by, created_at)
    VALUES (?, ?, ?, ?, ?, ?, 1, ?, ?)
  `).run(
    data.category_id || null,
    String(data.description).trim(),
    amount,
    data.supplier || null,
    data.method || null,
    Number(data.day_of_month) || 1,
    actorId,
    nowISO(),
  )
  audit(actorId, 'recurring_expense.create', 'recurring_expense', Number(result.lastInsertRowid))
  return { ok: true }
}

/** Create this month's expense for every recurring item missing one. */
export function generateRecurringExpenses (actorId = null) {
  const month = todayISO().slice(0, 7)
  const db = getDb()
  let created = 0
  for (const item of listRecurringExpenses()) {
    const exists = db.prepare("SELECT 1 FROM expenses WHERE recurring_id = ? AND expense_date LIKE ?")
      .get(item.id, month + '%')
    if (exists) continue
    const day = String(Math.min(Math.max(item.day_of_month, 1), 28)).padStart(2, '0')
    db.prepare(`
      INSERT INTO expenses
        (category_id, description, amount_cents, supplier, method, expense_date, recurring_id, created_by, created_at)
      VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
    `).run(item.category_id, item.description, item.amount_cents, item.supplier, item.method,
      `${month}-${day}`, item.id, actorId, nowISO())
    created++
  }
  if (created) audit(actorId, 'recurring_expense.generate', 'expense', null, { month, created })
  return { ok: true, created }
}

export function expenseTotal ({ from = null, to = null } = {}) {
  const filters = []
  const params = []
  if (from) { filters.push('expense_date >= ?'); params.push(from) }
  if (to) { filters.push('expense_date <= ?'); params.push(to) }
  const where = filters.length ? 'WHERE ' + filters.join(' AND ') : ''
  return getDb().prepare(`SELECT COALESCE(SUM(amount_cents), 0) AS total FROM expenses ${where}`).get(...params).total
}

// ---------------------------------------------------------------------------
// Reports / statistics
// ---------------------------------------------------------------------------
export function incomeReport ({ from, to }) {
  const today = todayISO()
  const start = isDate(from) ? from : today.slice(0, 7) + '-01'
  const end = isDate(to) ? to : today
  const rows = getDb().prepare(`
    SELECT p.*, u.first_name, u.last_name, u.username, u.dni,
           pl.name AS plan_name,
           m.first_name AS manager_first, m.last_name AS manager_last
      FROM payments p
      JOIN users u ON u.id = p.user_id
      LEFT JOIN plans pl ON pl.id = p.plan_id
      LEFT JOIN users m ON m.id = p.created_by
     WHERE p.created_at >= ? AND p.created_at <= ?
     ORDER BY p.created_at DESC
  `).all(start, end + 'T23:59:59.999Z')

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

export function dashboardStats () {
  const db = getDb()
  const today = todayISO()
  const month = today.slice(0, 7)
  const monthStart = month + '-01'
  const weekEnd = addDaysISO(today, 7)
  const grace = graceDays()
  const graceCutoff = addDaysISO(today, -grace)

  const socios = db.prepare("SELECT COUNT(*) AS n FROM users WHERE role = 'socio' AND active = 1").get().n
  const newThisMonth = db.prepare("SELECT COUNT(*) AS n FROM users WHERE role = 'socio' AND created_at >= ?").get(monthStart).n
  const activeMembers = db.prepare(`
    SELECT COUNT(DISTINCT user_id) AS n FROM memberships m
     WHERE m.status = 'active' AND m.ends_on >= ? AND m.user_id IN (SELECT id FROM users WHERE role = 'socio' AND active = 1)
  `).get(graceCutoff).n
  const expiring = db.prepare(`
    SELECT COUNT(DISTINCT user_id) AS n FROM memberships m
     WHERE m.status = 'active' AND m.ends_on >= ? AND m.ends_on <= ?
       AND m.user_id IN (SELECT id FROM users WHERE role = 'socio' AND active = 1)
  `).get(today, weekEnd).n
  const expired = Math.max(0, socios - activeMembers)
  const inside = db.prepare('SELECT COUNT(*) AS n FROM attendance WHERE check_out_at IS NULL').get().n
  const todayIncome = db.prepare("SELECT COALESCE(SUM(amount_cents),0) AS n FROM payments WHERE status = 'approved' AND created_at >= ?").get(today).n
  const monthIncome = db.prepare("SELECT COALESCE(SUM(amount_cents),0) AS n FROM payments WHERE status = 'approved' AND created_at >= ?").get(monthStart).n
  const monthExpenses = db.prepare('SELECT COALESCE(SUM(amount_cents),0) AS n FROM expenses WHERE expense_date >= ?').get(monthStart).n
  const yesterday = addDaysISO(today, -1)
  const todayVisitsCount = db.prepare('SELECT COUNT(*) AS n FROM attendance WHERE check_in_at >= ?').get(today).n
  const yesterdayVisits = db.prepare('SELECT COUNT(*) AS n FROM attendance WHERE check_in_at >= ? AND check_in_at < ?').get(yesterday, today).n

  const byPlan = db.prepare(`
    SELECT p.name, COUNT(*) AS n, SUM(p.price_cents) AS revenue
      FROM memberships m JOIN plans p ON p.id = m.plan_id
     WHERE m.status = 'active' AND m.ends_on >= ?
     GROUP BY p.id ORDER BY n DESC
  `).all(today)

  const last7 = db.prepare(`
    SELECT substr(check_in_at, 1, 10) AS day, COUNT(*) AS n
      FROM attendance
     WHERE check_in_at >= ?
     GROUP BY day ORDER BY day
  `).all(addDaysISO(today, -6))

  const peak = db.prepare(`
    SELECT substr(check_in_at, 12, 2) AS hour, COUNT(*) AS n
      FROM attendance WHERE check_in_at >= ?
     GROUP BY hour ORDER BY n DESC LIMIT 1
  `).get(addDaysISO(today, -30))

  return {
    socios, newThisMonth, activeMembers, expiring, expired, inside,
    todayIncome, monthIncome, monthExpenses, monthNet: monthIncome - monthExpenses,
    todayVisitsCount, yesterdayVisits, byPlan, last7,
    peakHour: peak ? Number(peak.hour) : null,
    today, month,
  }
}

export function userSocioStats (userId) {
  const db = getDb()
  const visits = db.prepare('SELECT COUNT(*) AS n FROM attendance WHERE user_id = ?').get(userId).n
  const last = db.prepare('SELECT check_in_at FROM attendance WHERE user_id = ? ORDER BY check_in_at DESC LIMIT 1').get(userId)
  const payments = db.prepare("SELECT COUNT(*) AS n, COALESCE(SUM(amount_cents),0) AS total FROM payments WHERE user_id = ? AND status = 'approved'").get(userId)
  return { visits, lastVisit: last?.check_in_at || null, payments: payments.n, paidTotal: payments.total }
}

export function listUserPhotos (userId, kind = null) {
  const filters = ['user_id = ?']
  const params = [userId]
  if (kind) { filters.push('kind = ?'); params.push(kind) }
  return getDb().prepare(`SELECT * FROM user_photos WHERE ${filters.join(' AND ')} ORDER BY created_at DESC`).all(...params)
}

export function countFacePhotos (userId) {
  return getDb().prepare("SELECT COUNT(*) AS n FROM user_photos WHERE user_id = ? AND kind = 'face'").get(userId).n
}

export function addUserPhoto (userId, kind, path) {
  getDb().prepare('INSERT INTO user_photos (user_id, kind, path, created_at) VALUES (?, ?, ?, ?)')
    .run(userId, kind, path, new Date().toISOString())
}

export function removeUserPhoto (photo) {
  getDb().prepare('DELETE FROM user_photos WHERE id = ?').run(photo.id)
}

export function setUserPhoto (userId, path) {
  getDb().prepare('UPDATE users SET photo_path = ? WHERE id = ?').run(path, userId)
}

export function updateUserProfile (userId, data) {
  try {
    getDb().prepare('UPDATE users SET first_name = ?, last_name = ?, phone = ?, email = ? WHERE id = ?')
      .run(data.first_name || null, data.last_name || null, data.phone || null,
        data.email ? String(data.email).trim().toLowerCase() : null, userId)
    return { ok: true }
  } catch (error) {
    if (String(error.message).includes('users.email')) return { error: 'Ese email ya está en uso.' }
    return { error: 'No se pudo actualizar el perfil.' }
  }
}

export function setUserStatus (userId, status) {
  getDb().prepare('UPDATE users SET status = ? WHERE id = ?').run(status, userId)
}

export function setUserConsent (userId, consent, version = 'v1') {
  getDb().prepare('UPDATE users SET consent_at = ?, consent_version = ? WHERE id = ?')
    .run(consent ? new Date().toISOString() : null, consent ? version : null, userId)
}

const cleanClinical = value => {
  const text = String(value ?? '').trim()
  return text ? text.slice(0, 2000) : null
}

/** Medical history is fetched separately so it never rides along in staff list payloads. */
export function getMedicalHistory (userId) {
  return getDb().prepare(`
    SELECT medical_conditions, medications, allergies, medical_notes, medical_updated_at
      FROM users WHERE id = ?
  `).get(userId) || null
}

export function hasMedicalHistory (userId) {
  const row = getDb().prepare('SELECT medical_updated_at FROM users WHERE id = ?').get(userId)
  return !!row?.medical_updated_at
}

export function updateMedicalHistory (userId, data) {
  const at = new Date().toISOString()
  getDb().prepare(`
    UPDATE users
       SET medical_conditions = ?, medications = ?, allergies = ?, medical_notes = ?, medical_updated_at = ?
     WHERE id = ?
  `).run(
    cleanClinical(data.medical_conditions),
    cleanClinical(data.medications),
    cleanClinical(data.allergies),
    cleanClinical(data.medical_notes),
    at,
    userId,
  )
  audit(userId, 'medical.update', 'user', userId)
  return { ok: true, medical_updated_at: at }
}

