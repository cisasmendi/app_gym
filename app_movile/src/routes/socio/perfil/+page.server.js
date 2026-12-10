import { fail } from '@sveltejs/kit'
import { requireRole, audit } from '#lib/server/auth.js'
import {
  countFacePhotos, listUserPhotos, addUserPhoto, removeUserPhoto,
  setUserStatus, setUserPhoto, setUserConsent, updateUserProfile,
  getMedicalHistory, updateMedicalHistory,
} from '#lib/server/gym.js'
import { saveImage, deleteImage } from '#lib/server/uploads.js'

export function load (event) {
  const user = requireRole(event, ['socio'])
  return {
    photos: listUserPhotos(user.id, 'face'),
    faces: countFacePhotos(user.id),
    medical: getMedicalHistory(user.id),
  }
}

export const actions = {
  upload: async event => {
    const user = requireRole(event, ['socio'])
    const data = await event.request.formData()
    const existing = countFacePhotos(user.id)
    const files = data.getAll('face').filter(file => file && typeof file !== 'string' && file.size > 0)
    const profile = data.get('profile')
    const hasProfile = profile && typeof profile !== 'string' && profile.size > 0

    if (!files.length && !hasProfile) return fail(400, { error: 'Seleccioná al menos una imagen.' })
    if (existing + files.length > 5) {
      return fail(400, { error: `Ya tenés ${existing} foto(s) facial(es). El máximo es 5.` })
    }

    for (const file of files) {
      const saved = await saveImage(file, user.id, 'face')
      if (saved.error) return fail(400, { error: saved.error })
      addUserPhoto(user.id, 'face', saved.path)
    }
    if (hasProfile) {
      const saved = await saveImage(profile, user.id, 'profile')
      if (saved.error) return fail(400, { error: saved.error })
      setUserPhoto(user.id, saved.path)
      addUserPhoto(user.id, 'profile', saved.path)
    }

    if (countFacePhotos(user.id) > 0) {
      if (user.status !== 'active') setUserStatus(user.id, 'active')
      if (!user.consent_at) setUserConsent(user.id, true)
    }
    audit(user.id, 'photos.upload', 'user', user.id, { faces: files.length, profile: hasProfile })
    return { message: 'Fotos guardadas correctamente.' }
  },

  withdraw: async event => {
    const user = requireRole(event, ['socio'])
    for (const photo of listUserPhotos(user.id, 'face')) {
      await deleteImage(photo.path)
      removeUserPhoto(photo)
    }
    setUserStatus(user.id, 'pending_photos')
    setUserConsent(user.id, false)
    audit(user.id, 'consent.withdraw', 'user', user.id)
    return { message: 'Consentimiento retirado. Se eliminaron tus fotos faciales; podés seguir ingresando de forma manual.' }
  },

  update: async event => {
    const user = requireRole(event, ['socio'])
    const data = await event.request.formData()
    const result = updateUserProfile(user.id, {
      first_name: String(data.get('first_name') || '').trim(),
      last_name: String(data.get('last_name') || '').trim(),
      phone: String(data.get('phone') || '').trim(),
      email: String(data.get('email') || '').trim().toLowerCase(),
    })
    if (result.error) return fail(400, { error: result.error })
    return { message: 'Perfil actualizado.' }
  },

  medical: async event => {
    const user = requireRole(event, ['socio'])
    const data = await event.request.formData()
    updateMedicalHistory(user.id, {
      medical_conditions: data.get('medical_conditions'),
      medications: data.get('medications'),
      allergies: data.get('allergies'),
      medical_notes: data.get('medical_notes'),
    })
    return { message: 'Historia clínica guardada.' }
  },
}
