<script>
  import MuscleExplorer from '../../components/MuscleExplorer.svelte'
  import { hydrateCatalogue, allExercises } from '../../lib/openGym/exercises.js'
  import { MUSCLES } from '../../lib/openGym/muscles.js'
  import { t, setLang, applyLang, langChange } from '../../lib/openGym/i18n.js'
  import { untrack } from 'svelte'

  let { data } = $props()

  // The catalogue and the initial language packs arrive from SQLite via +page.server.js.
  // They are read once, before any child component reads the catalogue, and hydrating
  // here keeps the existing openGym modules (search, muscle map, filters) working unchanged.
  const initialData = untrack(() => data)
  hydrateCatalogue(initialData.catalog, initialData.aliases)
  applyLang(initialData.lang, initialData.packs)

  const total = allExercises({}).length
  const query = new URLSearchParams(location.search).get('m')
  const initial = MUSCLES.includes(query) ? query : null

  let body = $state('male')
  let lang = $state(initialData.lang)

  async function changeLang (next) {
    lang = next
    localStorage.setItem('nuevo_pagina.lang', next)
    await setLang(next)
  }
</script>

{#key $langChange}
<main class="page">
  <header class="hdr">
    <div>
      <h1>{t('Explore muscles')}</h1>
      <div class="sub">{t('Svelte extraction · {0} exercises from the openGym catalogue', total.toLocaleString())}</div>
    </div>
    <div class="hdr-actions">
      <select class="lang" value={lang} aria-label={t('Language')} onchange={event => changeLang(event.currentTarget.value)}>
        <option value="es">Español</option>
        <option value="en">English</option>
      </select>
      <div class="seg body-toggle" role="group" aria-label={t('Body figure')}>
        <button type="button" class:on={body === 'male'} onclick={() => { body = 'male' }}>{t('Male')}</button>
        <button type="button" class:on={body === 'female'} onclick={() => { body = 'female' }}>{t('Female')}</button>
      </div>
    </div>
  </header>

  <MuscleExplorer {body} {initial} />

  <footer class="foot">
    {t('Local prototype · SvelteKit + SQLite · {0} exercises', total.toLocaleString())}
  </footer>
</main>
{/key}
