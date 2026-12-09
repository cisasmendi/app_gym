<script>
  import MuscleExplorer from '../../../components/MuscleExplorer.svelte'
  import { hydrateCatalogue, allExercises } from '../../../lib/openGym/exercises.js'
  import { applyLang } from '../../../lib/openGym/i18n.js'
  import { untrack } from 'svelte'

  let { data } = $props()

  // Same bootstrap as /explorador: the catalogue comes from SQLite and is hydrated once,
  // before MuscleExplorer reads it, so the muscle map and filters work unchanged.
  const initialData = untrack(() => data)
  hydrateCatalogue(initialData.catalog, initialData.aliases)
  applyLang(initialData.lang, initialData.packs)

  const total = allExercises({}).length
  let body = $state('male')
</script>

<main class="page">
  <header class="hdr">
    <div>
      <h1>Ejercicios que podés hacer</h1>
      <div class="sub">{total.toLocaleString('es-AR')} ejercicios del catálogo. Elegí un músculo para ver una rutina posible.</div>
    </div>
    <div class="hdr-actions">
      <div class="seg body-toggle" role="group" aria-label="Figura corporal">
        <button type="button" class:on={body === 'male'} onclick={() => { body = 'male' }}>Hombre</button>
        <button type="button" class:on={body === 'female'} onclick={() => { body = 'female' }}>Mujer</button>
      </div>
    </div>
  </header>

  <MuscleExplorer {body} initial={null} />

  <p class="note" style="margin-top:16px">
    Catálogo de referencia. Si tenés dudas o una lesión, consultá con un profesor antes de empezar.
  </p>
</main>
