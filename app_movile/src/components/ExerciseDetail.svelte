<script>
  import { MUSCLE_NAME, muscleWeightsOf } from '../lib/openGym/muscles.js'
  import { t, instrFor, descFor, exerciseNameFor, exerciseNameClass, detailsVersion } from '../lib/openGym/i18n.js'
  import { inventory, inventoryByCatalog } from '../lib/stores/inventory.js'
  import { getMediaBlobUrl } from '../lib/api/client.js'
  import BodyMap from './BodyMap.svelte'

  let { ex, figure = 'male', onclose } = $props()

  let steps = $state([])
  let description = $state('')
  let photoUrl = $state(null)
  let videoUrl = $state(null)
  let mediaError = $state('')

  const weights = $derived(muscleWeightsOf(ex))
  const gymExercise = $derived(inventoryByCatalog($inventory.items).get(String(ex.id)) || null)
  const weightRows = $derived(Object.entries(weights)
    .filter(([, weight]) => weight > 0)
    .sort((a, b) => b[1] - a[1] || (MUSCLE_NAME[a[0]] || '').localeCompare(MUSCLE_NAME[b[0]] || '')))
  const total = $derived(weightRows.reduce((sum, [, weight]) => sum + weight, 0))
  const pct = weight => (total ? Math.round((weight / total) * 100) : 0)

  $effect(() => {
    $detailsVersion
    if (!ex?.id) { steps = []; description = ''; return }
    steps = instrFor(ex)
    description = descFor(ex)
  })

  $effect(() => {
    const gymId = $inventory.gymId
    const photoAssetId = gymExercise?.photoAssetId || gymExercise?.thumbAssetId
    const videoAssetId = gymExercise?.videoAssetId
    photoUrl = null
    videoUrl = null
    mediaError = ''
    if (!gymId) return
    let alive = true
    if (photoAssetId) {
      getMediaBlobUrl(gymId, photoAssetId)
        .then(url => { if (alive) photoUrl = url })
        .catch(() => { if (alive) mediaError = 'No se pudo cargar la foto de la máquina.' })
    }
    if (videoAssetId) {
      getMediaBlobUrl(gymId, videoAssetId)
        .then(url => { if (alive) videoUrl = url })
        .catch(() => { if (alive) mediaError = 'No se pudo cargar el video de la máquina.' })
    }
    return () => { alive = false }
  })
</script>

<svelte:window onkeydown={event => { if (event.key === 'Escape') onclose() }} />

<div class="sheet-back" role="presentation"
     onclick={event => { if (event.target === event.currentTarget) onclose() }}>
  <div class="sheet" role="dialog" aria-modal="true" aria-label={exerciseNameFor(ex)} tabindex="-1">
    <div class="sheet-head">
      <div>
        <h2 class={exerciseNameClass(ex)}>{exerciseNameFor(ex)}</h2>
        <div class="sub">{t(ex.bp)} · {t(ex.eq)}</div>
      </div>
      <button type="button" class="iconbtn" aria-label={t('Close')} onclick={onclose}>×</button>
    </div>

    <h3 class="sec">{t('Muscle stimulus')}</h3>
    <BodyMap body={figure} load={weights} className="detail-map" />

    <div class="tags">
      <span class="tag acc">{t(MUSCLE_NAME[ex.tg] || ex.tg)}</span>
      <span class="tag">{t(ex.bp)}</span>
      <span class="tag">{t(ex.eq)}</span>
      {#if ex.cat}<span class="tag">{t(ex.cat)}</span>{/if}
    </div>

    <div class="weights">
      {#each weightRows as [slug, weight]}
        <div class="wrow">
          <span class="wname">{t(MUSCLE_NAME[slug] || slug)}</span>
          <span class="wbar"><i style={'width:' + pct(weight) + '%'}></i></span>
          <span class="wval">{pct(weight)}%</span>
        </div>
      {/each}
    </div>

    <h3 class="sec">{t('Gym machine')}</h3>
    {#if gymExercise}
      <div class="inv-box">
        <div class="row between">
          <strong>{gymExercise.name}</strong>
          <span class="badge {gymExercise.available ? 'ok' : 'warn'}">{gymExercise.available ? 'Disponible' : 'No disponible'}</span>
        </div>
        {#if gymExercise.machineName}<div class="sub" style="margin-top:4px">Máquina: {gymExercise.machineName}</div>{/if}
        {#if gymExercise.notes}<p class="desc" style="margin-top:8px">{gymExercise.notes}</p>{/if}
        {#if videoUrl}
          <video class="detail-img detail-video" style="margin-top:12px" src={videoUrl}
                 poster={photoUrl || undefined} controls autoplay loop muted playsinline></video>
        {:else if photoUrl}
          <img class="detail-img" style="margin-top:12px" src={photoUrl} alt={gymExercise.name} />
        {:else}
          <p class="note" style="margin-top:10px">La sede cargó este ejercicio sin foto ni video.</p>
        {/if}
        {#if mediaError}<div class="alert error" style="margin-top:10px">{mediaError}</div>{/if}
      </div>
    {:else}
      <p class="note">Este ejercicio no está cargado en el inventario de tu sede.</p>
    {/if}

    {#if description}
      <h3 class="sec">{t('About')}</h3>
      <p class="desc">{description}</p>
    {/if}

    {#if steps.length}
      <h3 class="sec">{t('How to do it')}</h3>
      <ol class="steps">
        {#each steps as step}<li>{step}</li>{/each}
      </ol>
    {/if}
  </div>
</div>
