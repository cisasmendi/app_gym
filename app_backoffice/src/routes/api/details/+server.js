import { getDetails } from '#lib/server/catalog.js'

export function GET ({ url }) {
  const lang = url.searchParams.get('lang') === 'en' ? 'en' : 'es'
  return Response.json(getDetails(lang), {
    headers: { 'cache-control': 'public, max-age=3600' },
  })
}
