import { fail } from '@sveltejs/kit'
import { requireRole } from '#lib/server/auth.js'
import {
  listGymExercises, createGymExercise, updateGymExercise,
  deleteGymExercise, uploadGymMedia, getCatalogue,
} from '#lib/server/gym.js'

export async function load (event) {
  requireRole(event, ['admin'])
  const q = String(event.url.searchParams.get('q') || '').trim()
  const items = await listGymExercises()
  let catalog = []
  if (q) {
    const all = await getCatalogue()
    const needle = q.toLowerCase()
    catalog = all
      .filter(ex => String(ex.n || '').toLowerCase().includes(needle))
      .slice(0, 40)
      .map(ex => ({ id: ex.id, name: ex.n, bodyPart: ex.bp }))
  }
  return { items, q, catalog }
}

export const actions = {
  create: async event => {
    requireRole(event, ['admin'])
    const data = await event.request.formData()
    const result = await createGymExercise({
      catalog_exercise_id: data.get('catalog_exercise_id'),
      name: data.get('name'),
      machine_name: data.get('machine_name'),
      notes: data.get('notes'),
      available: data.get('available') === 'on',
    })
    if (result.error) return fail(400, { error: result.error })
    return { message: 'Ejercicio agregado.' }
  },

  update: async event => {
    requireRole(event, ['admin'])
    const data = await event.request.formData()
    const result = await updateGymExercise(data.get('id'), {
      machine_name: data.get('machine_name') ?? '',
      notes: data.get('notes') ?? '',
      available: data.get('available') === 'on',
    })
    if (result.error) return fail(400, { error: result.error })
    return { message: 'Ejercicio actualizado.' }
  },

  remove: async event => {
    requireRole(event, ['admin'])
    const data = await event.request.formData()
    const result = await deleteGymExercise(data.get('id'))
    if (result.error) return fail(400, { error: result.error })
    return { message: 'Ejercicio eliminado.' }
  },

  upload: async event => {
    requireRole(event, ['admin'])
    const data = await event.request.formData()
    const id = data.get('id')
    const photo = data.get('photo')
    const video = data.get('video')
    const hasPhoto = photo && typeof photo !== 'string' && photo.size > 0
    const hasVideo = video && typeof video !== 'string' && video.size > 0
    if (!hasPhoto && !hasVideo) return fail(400, { error: 'Elegí una foto o un video.' })

    const patch = {}
    if (hasPhoto) {
      const uploaded = await uploadGymMedia(photo, 'photo')
      if (uploaded.error) return fail(400, { error: uploaded.error })
      patch.photo_asset_id = uploaded.id
    }
    if (hasVideo) {
      const uploaded = await uploadGymMedia(video, 'video')
      if (uploaded.error) return fail(400, { error: uploaded.error })
      patch.video_asset_id = uploaded.id
    }
    const result = await updateGymExercise(id, patch)
    if (result.error) return fail(400, { error: result.error })
    return { message: 'Media actualizada.' }
  },
}
