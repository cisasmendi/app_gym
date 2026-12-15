<script>
  import { gifSrc, imgSrc, isVideoSrc } from '../lib/openGym/exercises.js'
  import { MUSCLE_NAME, muscleWeightsOf } from '../lib/openGym/muscles.js'
  import { t, instrFor, descFor, exerciseNameFor, exerciseNameClass, detailsVersion } from '../lib/openGym/i18n.js'

  let { ex, figure = 'male', onclose } = $props()

  let steps = $state([])
  let description = $state('')
  let clipOk = $state(true)
  let still = $derived(imgSrc(ex, figure))
  let clip = $derived(gifSrc(ex, figure))
  let weights = $derived(Object.entries(muscleWeightsOf(ex))
    .filter(([, weight]) => weight > 0)
    .sort((a, b) => b[1] - a[1] || MUSCLE_NAME[a[0]]?.localeCompare(MUSCLE_NAME[b[0]] ?? '')))
  let total = $derived(weights.reduce((sum, [, weight]) => sum + weight, 0))

  const pct = weight => total ? Math.round(weight / total * 100) : 0

  $effect(() => {
    $detailsVersion
    if (!ex?.id) { steps = []; description = ''; return }
    steps = instrFor(ex)
    description = descFor(ex)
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

    {#if clip && isVideoSrc(clip) && clipOk}
      <video class="detail-img detail-video" src={clip} poster={still}
             autoplay loop muted playsinline
             onerror={() => { clipOk = false }}></video>
    {:else if still}
      <img class="detail-img" src={still} alt={exerciseNameFor(ex)} loading="lazy"
           onerror={event => { event.currentTarget.style.visibility = 'hidden' }} />
    {/if}

    <div class="tags">
      <span class="tag acc">{t(MUSCLE_NAME[ex.tg] || ex.tg)}</span>
      <span class="tag">{t(ex.bp)}</span>
      <span class="tag">{t(ex.eq)}</span>
      {#if ex.cat}<span class="tag">{t(ex.cat)}</span>{/if}
    </div>

    <h3 class="sec">{t('Muscle stimulus')}</h3>
    <div class="weights">
      {#each weights as [slug, weight]}
        <div class="wrow">
          <span class="wname">{t(MUSCLE_NAME[slug] || slug)}</span>
          <span class="wbar"><i style={'width:' + pct(weight) + '%'}></i></span>
          <span class="wval">{pct(weight)}%</span>
        </div>
      {/each}
    </div>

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
