import { getDetails } from '#lib/server/gym.js'

export async function GET ({ url }) {
  const lang = url.searchParams.get('lang') === 'en' ? 'en' : 'es'
  const details = await getDetails(lang)
  return Response.json(details, {
    headers: { 'cache-control': 'public, max-age=3600' },
  })
}
