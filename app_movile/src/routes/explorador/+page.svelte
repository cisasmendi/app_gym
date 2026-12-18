<script>
  import CatalogExplorer from '../../components/CatalogExplorer.svelte'
  import { MUSCLES } from '../../lib/openGym/muscles.js'
  import { t } from '../../lib/openGym/i18n.js'

  const query = typeof location !== 'undefined' ? new URLSearchParams(location.search).get('m') : null
  const initial = MUSCLES.includes(query) ? query : null
</script>

<main class="page">
  <header class="hdr">
    <div>
      <h1>{t('Explore muscles')}</h1>
      <div class="sub">Elegí un músculo para ver los ejercicios que lo entrenan.</div>
    </div>
  </header>

  <CatalogExplorer {initial} allowLang allowFigure />

  <p class="note" style="margin-top:16px">
    Catálogo de referencia. Si tenés dudas o una lesión, consultá con un profesor antes de empezar.
  </p>
</main>
