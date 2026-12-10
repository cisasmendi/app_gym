import { getLangPacks } from '#lib/server/catalog.js'

export function GET ({ params }) {
  const lang = params.lang === 'en' ? 'en' : params.lang
  return Response.json(getLangPacks(lang), {
    headers: { 'cache-control': 'public, max-age=3600' },
  })
}
