// Formato y etiquetas de cliente (fechas, dinero, roles, estados) para la API v1.
export const money = cents =>
  new Intl.NumberFormat('es-AR', {
    style: 'currency',
    currency: 'ARS',
    maximumFractionDigits: 0,
  }).format((Number(cents) || 0) / 100)

export const dateOnly = iso => {
  if (!iso) return '—'
  const date = new Date(String(iso).length === 10 ? iso + 'T12:00:00' : iso)
  return new Intl.DateTimeFormat('es-AR', { day: '2-digit', month: '2-digit', year: 'numeric' }).format(date)
}

export const dateTime = iso => {
  if (!iso) return '—'
  const date = new Date(iso)
  return new Intl.DateTimeFormat('es-AR', {
    day: '2-digit', month: '2-digit', year: 'numeric', hour: '2-digit', minute: '2-digit',
  }).format(date)
}

export const timeOnly = iso => {
  if (!iso) return '—'
  return new Intl.DateTimeFormat('es-AR', { hour: '2-digit', minute: '2-digit' }).format(new Date(iso))
}

export const fullName = user => {
  if (!user) return '—'
  return [user.firstName, user.lastName].filter(Boolean).join(' ') || user.email || '—'
}

export const initials = user => {
  const parts = [user?.firstName, user?.lastName].filter(Boolean)
  if (!parts.length) return (user?.email || '?').slice(0, 2).toUpperCase()
  return parts.map(part => part[0]).join('').slice(0, 2).toUpperCase()
}

export const ROLE_LABEL = {
  OWNER: 'Owner',
  ADMIN: 'Administrador',
  MANAGER: 'Manager',
  TRAINER: 'Trainer',
  SOCIO: 'Socio',
}

export const METHOD_LABEL = {
  cash: 'Efectivo',
  card: 'Tarjeta (POS)',
  transfer: 'Transferencia',
  other: 'Otro',
  mercadopago: 'Mercado Pago',
}

export const PAYMENT_STATUS = {
  approved: { label: 'Aprobado', badge: 'ok' },
  pending: { label: 'Pendiente', badge: 'warn' },
  rejected: { label: 'Rechazado', badge: 'bad' },
  voided: { label: 'Anulado', badge: 'bad' },
}

export const MEMBER_STATE = {
  active: { label: 'Activa', badge: 'ok' },
  expiring: { label: 'Por vencer', badge: 'warn' },
  grace: { label: 'Período de gracia', badge: 'warn' },
  expired: { label: 'Vencida', badge: 'bad' },
  none: { label: 'Sin membresía', badge: '' },
}

export const USER_STATUS = {
  active: { label: 'Activo', badge: 'ok' },
  pending_photos: { label: 'Pendiente de fotos', badge: 'warn' },
  inactive: { label: 'Inactivo', badge: 'bad' },
}

export const duration = (fromIso, toIso) => {
  if (!fromIso) return '—'
  const from = new Date(fromIso).getTime()
  const to = toIso ? new Date(toIso).getTime() : Date.now()
  const minutes = Math.max(0, Math.round((to - from) / 60000))
  if (minutes < 60) return `${minutes} min`
  const hours = Math.floor(minutes / 60)
  const rest = minutes % 60
  return `${hours} h ${rest} min`
}

export const monthLabel = iso => {
  if (!iso) return ''
  const date = new Date(iso.length === 7 ? iso + '-01T12:00:00' : iso)
  return new Intl.DateTimeFormat('es-AR', { month: 'long', year: 'numeric' }).format(date)
}
