// Deep links para Capacitor (esquema opengym://) y navegación web.
import { Capacitor } from '@capacitor/core'
import { App } from '@capacitor/app'

const PREFIXES = ['/socio', '/trainer', '/explorador', '/login']

export function parseDeepLink (url) {
  if (!url) return null
  try {
    const parsed = new URL(url)
    let path = ''
    if (parsed.protocol === 'opengym:') {
      const host = parsed.hostname ? `/${parsed.hostname}` : ''
      path = host + parsed.pathname
    } else {
      path = parsed.pathname || ''
    }
    if (!path.startsWith('/')) path = '/' + path
    if (path === '/rutina') path = '/socio/rutina'
    if (path === '/ejercicios') path = '/socio/ejercicios'
    if (path === '/perfil') path = '/socio/perfil'
    if (path === '/pagos') path = '/socio/pagos'
    const base = path.split('?')[0]
    if (!PREFIXES.some(prefix => base === prefix || base.startsWith(prefix + '/'))) return null
    return path
  } catch {
    if (typeof url === 'string' && url.startsWith('/')) {
      const base = url.split('?')[0]
      if (PREFIXES.some(prefix => base === prefix || base.startsWith(prefix + '/'))) return url
    }
    return null
  }
}

export async function initDeepLinks (navigate) {
  if (!Capacitor.isNativePlatform()) return () => {}
  const listener = await App.addListener('appUrlOpen', event => {
    const path = parseDeepLink(event?.url)
    if (path) navigate(path)
  })
  try {
    const launch = await App.getLaunchUrl()
    if (launch?.url) {
      const path = parseDeepLink(launch.url)
      if (path) navigate(path)
    }
  } catch { /* no launch url */ }
  return () => {
    try { listener.remove() } catch { /* noop */ }
  }
}
