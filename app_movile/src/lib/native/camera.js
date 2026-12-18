// Cámara/galería con Capacitor Camera y fallback web para fotos faciales/perfil.
import { Capacitor } from '@capacitor/core'
import { Camera, CameraResultType, CameraSource } from '@capacitor/camera'

export const isNativePlatform = () => Capacitor.isNativePlatform()

const mimeFor = format => {
  const f = String(format || 'jpeg').toLowerCase()
  if (f === 'png') return 'image/png'
  if (f === 'webp') return 'image/webp'
  return 'image/jpeg'
}

function fileFromBase64 (base64, format, prefix = 'foto') {
  const bytes = atob(base64)
  const buffer = new Uint8Array(bytes.length)
  for (let i = 0; i < bytes.length; i++) buffer[i] = bytes.charCodeAt(i)
  const ext = String(format || 'jpeg').toLowerCase()
  return new File([buffer], `${prefix}-${Date.now()}.${ext}`, { type: mimeFor(format) })
}

async function fileFromWebPath (webPath, format, prefix, index = 0) {
  const response = await fetch(webPath)
  const blob = await response.blob()
  const ext = String(format || 'jpeg').toLowerCase()
  return new File([blob], `${prefix}-${Date.now()}-${index}.${ext}`, {
    type: blob.type || mimeFor(format),
  })
}

function pickOnWeb ({ multiple = false, capture = false } = {}) {
  return new Promise(resolve => {
    if (typeof document === 'undefined') return resolve([])
    const input = document.createElement('input')
    input.type = 'file'
    input.accept = 'image/jpeg,image/png,image/webp,image/*'
    if (multiple) input.multiple = true
    if (capture) input.setAttribute('capture', 'user')
    input.style.position = 'fixed'
    input.style.left = '-9999px'
    document.body.appendChild(input)
    let settled = false
    const finish = files => {
      if (settled) return
      settled = true
      input.remove()
      resolve(files || [])
    }
    input.addEventListener('change', () => finish(Array.from(input.files || [])))
    input.addEventListener('cancel', () => finish([]))
    input.click()
  })
}

async function pickNativeSingle ({ source = 'photos', prefix = 'foto' } = {}) {
  const photo = await Camera.getPhoto({
    quality: 82,
    allowEditing: false,
    correctOrientation: true,
    saveToGallery: false,
    resultType: CameraResultType.Base64,
    source: source === 'camera' ? CameraSource.Camera : CameraSource.Photos,
  })
  if (photo?.base64String) return fileFromBase64(photo.base64String, photo.format, prefix)
  if (photo?.webPath) return fileFromWebPath(photo.webPath, photo.format, prefix, 0)
  return null
}

async function pickNativeMultiple ({ limit = 5, prefix = 'foto' } = {}) {
  const remaining = Math.max(1, Math.min(Number(limit) || 5, 5))
  try {
    const result = await Camera.pickImages({ quality: 82, limit: remaining })
    const files = []
    for (let i = 0; i < (result?.photos || []).length; i++) {
      const photo = result.photos[i]
      if (photo?.base64String) {
        files.push(fileFromBase64(photo.base64String, photo.format, prefix + '-' + i))
      } else if (photo?.webPath) {
        files.push(await fileFromWebPath(photo.webPath, photo.format, prefix, i))
      }
    }
    return files
  } catch (error) {
    // Algunas versiones nativas no exponen pickImages; se cae a una foto por vez.
    if (error?.message && /cancel/i.test(error.message)) return []
    const single = await pickNativeSingle({ source: 'photos', prefix })
    return single ? [single] : []
  }
}

/** Elige UNA imagen (cámara o galería) y devuelve un File o null. */
export async function pickImage ({ source = 'photos', prefix = 'foto' } = {}) {
  try {
    if (!isNativePlatform()) {
      const files = await pickOnWeb({ multiple: false, capture: source === 'camera' })
      return files[0] || null
    }
    return await pickNativeSingle({ source, prefix })
  } catch (error) {
    if (/cancel/i.test(error?.message || '')) return null
    throw error
  }
}

/** Elige VARIAS imágenes de la galería (hasta `limit`) y devuelve File[]. */
export async function pickImages ({ limit = 5, prefix = 'foto' } = {}) {
  try {
    if (!isNativePlatform()) {
      return await pickOnWeb({ multiple: true, capture: false })
    }
    return await pickNativeMultiple({ limit, prefix })
  } catch (error) {
    if (/cancel/i.test(error?.message || '')) return []
    throw error
  }
}
