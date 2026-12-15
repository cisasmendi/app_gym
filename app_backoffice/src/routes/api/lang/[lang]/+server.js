import { getLangPacks } from '#lib/server/gym.js'

export async function GET ({ params }) {
  const lang = params.lang === 'en' ? 'en' : params.lang
  const packs = await getLangPacks(lang)
  return Response.json(packs, {
    headers: { 'cache-control': 'public, max-age=3600' },
  })
}
