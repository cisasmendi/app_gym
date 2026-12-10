import { requireRole } from '#lib/server/auth.js'
import { attendanceForUser, todayISO, addDaysISO } from '#lib/server/gym.js'

export function load (event) {
  const user = requireRole(event, ['socio'])
  const requested = event.url.searchParams.get('range')
  const range = requested === 'month' ? 'month' : requested === 'all' ? 'all' : 'week'
  const today = todayISO()
  const from = range === 'month' ? today.slice(0, 7) + '-01' : range === 'week' ? addDaysISO(today, -6) : null
  const visits = attendanceForUser(user.id, { from, to: today, limit: 500 })
  return { range, visits, today }
}
