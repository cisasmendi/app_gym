// Inventario de ejercicios de la sede (gym_exercises) con foto/video por media_assets.
import { writable, get } from 'svelte/store'
import { apiGet } from '../api/client.js'

export const inventory = writable({
  gymId: null,
  items: [],
  loading: false,
  loaded: false,
  error: '',
})

let inFlight = null
let inFlightGym = null

export function loadInventory (gymId, { force = false } = {}) {
  if (!gymId) return Promise.resolve([])
  const state = get(inventory)
  if (!force && state.loaded && state.gymId === gymId) return Promise.resolve(state.items)
  if (inFlight && inFlightGym === gymId && !force) return inFlight

  inventory.set({ ...state, gymId, loading: true, error: '' })
  inFlightGym = gymId
  inFlight = apiGet(`/gyms/${gymId}/exercises`)
    .then(data => {
      const items = Array.isArray(data?.items) ? data.items : []
      inventory.set({ gymId, items, loading: false, loaded: true, error: '' })
      return items
    })
    .catch(error => {
      inventory.update(s => ({ ...s, loading: false, error: error?.message || 'No se pudo cargar el inventario.' }))
      throw error
    })
    .finally(() => {
      if (inFlightGym === gymId) {
        inFlight = null
        inFlightGym = null
      }
    })
  return inFlight
}

export function inventoryByCatalog (items) {
  const map = new Map()
  for (const item of items || []) {
    if (item?.catalogExerciseId) map.set(String(item.catalogExerciseId), item)
  }
  return map
}

export function inventoryIndex (items) {
  const map = new Map()
  for (const item of items || []) {
    if (item?.id != null) map.set(item.id, item)
  }
  return map
}

export function invalidateInventory () {
  inventory.update(s => ({ ...s, loaded: false }))
}
