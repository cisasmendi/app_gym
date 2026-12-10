import { getCatalogue, getAliases, getLangPacks } from '#lib/server/catalog.js'

export function load ({ cookies }) {
  const lang = cookies.get('lang') === 'en' ? 'en' : 'es'
  return {
    catalog: getCatalogue(),
    aliases: getAliases(),
    lang,
    packs: getLangPacks(lang),
  }
}
