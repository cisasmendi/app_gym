// Notificaciones push con Capacitor. Registra el dispositivo, guarda el token y
// navega cuando el usuario toca una notificación con data.link.
import { writable } from 'svelte/store'
import { Capacitor } from '@capacitor/core'
import { PushNotifications } from '@capacitor/push-notifications'
import { parseDeepLink } from './deeplinks.js'

const TOKEN_KEY = 'opengym.pushToken'

export const pushState = writable({
  supported: false,
  granted: false,
  token: null,
  error: '',
})

let listenersBound = false
let initialized = false

export async function initPush ({ onNavigate } = {}) {
  if (!Capacitor.isNativePlatform()) {
    pushState.set({ supported: false, granted: false, token: null, error: '' })
    return pushState
  }
  if (initialized) return pushState
  initialized = true
  try {
    let permission = await PushNotifications.checkPermissions()
    if (permission.receive === 'prompt' || permission.receive === 'prompt-with-rationale') {
      permission = await PushNotifications.requestPermissions()
    }
    if (permission.receive !== 'granted') {
      pushState.set({ supported: true, granted: false, token: null, error: '' })
      return pushState
    }
    if (!listenersBound) {
      listenersBound = true
      await PushNotifications.addListener('registration', token => {
        try { localStorage.setItem(TOKEN_KEY, token.value) } catch { /* noop */ }
        pushState.update(s => ({ ...s, granted: true, token: token.value, error: '' }))
      })
      await PushNotifications.addListener('registrationError', error => {
        pushState.update(s => ({ ...s, error: error?.error || 'No se pudo registrar push' }))
      })
      await PushNotifications.addListener('pushNotificationReceived', notification => {
        // En primer plano el SO no muestra la notificación: se registra para depuración.
        pushState.update(s => ({ ...s, last: notification }))
      })
      await PushNotifications.addListener('pushNotificationActionPerformed', action => {
        const link = action?.notification?.data?.link || action?.notification?.data?.url
        const path = parseDeepLink(link)
        if (path) onNavigate?.(path)
      })
    }
    await PushNotifications.register()
    const token = (typeof localStorage !== 'undefined' && localStorage.getItem(TOKEN_KEY)) || null
    pushState.update(s => ({ ...s, supported: true, granted: true, token: token || s.token, error: '' }))
  } catch (error) {
    pushState.update(s => ({ ...s, error: error?.message || 'Push no disponible' }))
  }
  return pushState
}

export function currentPushToken () {
  try { return localStorage.getItem(TOKEN_KEY) } catch { return null }
}
