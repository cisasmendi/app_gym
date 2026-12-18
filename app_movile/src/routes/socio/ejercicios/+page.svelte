<script>
  import CatalogExplorer from '../../../components/CatalogExplorer.svelte'
  import { t } from '../../../lib/openGym/i18n.js'
</script>

<main class="page">
  <header class="hdr">
    <div>
      <h1>Ejercicios que podés hacer</h1>
      <div class="sub">Explorá el catálogo por músculo y mirá la máquina de tu sede cuando esté cargada.</div>
    </div>
  </header>

  <CatalogExplorer initial={null} allowFigure />

  <p class="note" style="margin-top:16px">
    {t('Catálogo de referencia. Si tenés dudas o una lesión, consultá con un profesor antes de empezar.')}
  </p>
</main>
