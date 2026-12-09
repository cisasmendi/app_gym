// The small helpers muscles.js needs, copied from the main frontend so this SPA can load that
// module without pulling workout-model, format, queue and history (and their dependency trees).
// Keep in step with:
//   frontend/src/lib/workout-model.js  (phaseForSet, isWarmupRow)
//   frontend/src/lib/format.js         (isoOf, todayISO, weekDayOffset, startOfWeek, weekKey, MONDAY)
//   frontend/src/lib/history.js        (workoutAt)
//   frontend/src/lib/queue.js          (queueOf)

const objectOf = value => value && typeof value === 'object' && !Array.isArray(value) ? value : {}

function normalizedPhase(value, fallback = 'work') {
  const token = typeof value === 'string' ? value.trim().toLowerCase() : ''
  if (token === 'warmup' || token === 'warm-up' || token === 'warm_up') return 'warmup'
  if (token === 'work') return 'work'
  return fallback === 'warmup' ? 'warmup' : 'work'
}

export function phaseForSet(set, fallback = 'work') {
  const source = objectOf(set)
  if (source.phase != null && source.phase !== '') return normalizedPhase(source.phase, fallback)
  return source.warmup === true ? 'warmup' : normalizedPhase(undefined, fallback)
}

export function isWarmupRow(set) {
  return phaseForSet(set) === 'warmup'
}

export const MONDAY = 1
export const isoOf = d =>
  d.getFullYear() + '-' + String(d.getMonth() + 1).padStart(2, '0') + '-' + String(d.getDate()).padStart(2, '0')
export const todayISO = () => isoOf(new Date())
export const weekDayOffset = (day, ws = MONDAY) => (day - ws + 7) % 7

export function startOfWeek(iso, ws = MONDAY) {
  const d = new Date(iso + 'T12:00:00')
  d.setDate(d.getDate() - weekDayOffset(d.getDay(), ws))
  return d
}

const weekKeys = new Map()
export const weekKey = (iso, ws = MONDAY) => {
  if (typeof iso !== 'string') return isoOf(startOfWeek(iso, ws))
  const k = ws + '|' + iso
  let v = weekKeys.get(k)
  if (v === undefined) {
    if (weekKeys.size >= 20000) weekKeys.clear()
    v = isoOf(startOfWeek(iso, ws))
    weekKeys.set(k, v)
  }
  return v
}

export const workoutAt = w => {
  if (Number.isFinite(w?.start)) return w.start
  const day = w?.d
  return typeof day === 'string' && /^\d{4}-\d{2}-\d{2}$/.test(day)
    ? new Date(day + 'T12:00:00').getTime()
    : NaN
}

export const queueOf = S => {
  const q = S?.queue
  if (!q || typeof q !== 'object' || !Array.isArray(q.ids)) return null
  if (q.strict === true && !(q.since > 0)) return null
  const routines = Array.isArray(S.routines) ? S.routines : []
  const ids = q.ids.filter((id, i) => q.ids.indexOf(id) === i && routines.some(r => r.id === id))
  if (!ids.length) return null
  const startsOn = typeof q.startsOn === 'string' ? q.startsOn : (q.since > 0 ? isoOf(new Date(q.since)) : null)
  if (!startsOn) return null
  return { ...q, ids, startsOn }
}
