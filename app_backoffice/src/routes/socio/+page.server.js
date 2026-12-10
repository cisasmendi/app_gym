import { requireRole } from '#lib/server/auth.js'
import {
  membershipSummary, membershipHistory, listPayments, userSocioStats,
  attendanceForUser, countFacePhotos, hasMedicalHistory,
} from '#lib/server/gym.js'

export function load (event) {
  const user = requireRole(event, ['socio'])
  return {
    summary: membershipSummary(user.id),
    history: membershipHistory(user.id, 5),
    payments: listPayments({ userId: user.id, limit: 5 }),
    stats: userSocioStats(user.id),
    recent: attendanceForUser(user.id, { limit: 5 }),
    facePhotos: countFacePhotos(user.id),
    medicalComplete: hasMedicalHistory(user.id),
  }
}
