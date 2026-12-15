import { requireUser } from '#lib/server/auth.js'
import { getCatalogue, getAliases, getLangPacks } from '#lib/server/gym.js'

export async function load (event) {
  requireUser(event)
  const lang = event.cookies.get('lang') === 'en' ? 'en' : 'es'
  const [catalog, aliases, packs] = await Promise.all([
    getCatalogue(),
    getAliases(),
    getLangPacks(lang),
  ])
  return { catalog, aliases, lang, packs }
}
