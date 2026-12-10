import { requireRole } from '#lib/server/auth.js'
import { dashboardStats, listPayments, recentAttempts, listPlans } from '#lib/server/gym.js'

export function load (event) {
  requireRole(event, ['admin'])
  return {
    stats: dashboardStats(),
    recent: listPayments({ limit: 8 }),
    attempts: recentAttempts(8),
    plans: listPlans(),
  }
}
