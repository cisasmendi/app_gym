import { requireRole } from '#lib/server/auth.js'
import { getCatalogue, getAliases, getLangPacks } from '#lib/server/catalog.js'

export function load (event) {
  requireRole(event, ['socio'])
  return {
    catalog: getCatalogue(),
    aliases: getAliases(),
    lang: 'es',
    packs: getLangPacks('es'),
  }
}
