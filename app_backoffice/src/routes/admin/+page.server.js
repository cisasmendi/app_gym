import { requireRole } from '#lib/server/auth.js'
import { dashboardStats, listPayments, recentAttempts, listPlans } from '#lib/server/gym.js'

export async function load (event) {
  requireRole(event, ['admin'])
  const [stats, recent, attempts, plans] = await Promise.all([
    dashboardStats(),
    listPayments({ limit: 8 }),
    recentAttempts(8),
    listPlans(),
  ])
  return { stats, recent, attempts, plans }
}
