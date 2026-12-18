<script>
  import { MUSCLE_NAME, muscleWeightsOf } from '../lib/openGym/muscles.js'
  import { t, exerciseNameFor, exerciseNameClass } from '../lib/openGym/i18n.js'
  import { inventory, inventoryByCatalog } from '../lib/stores/inventory.js'
  import { getMediaBlobUrl } from '../lib/api/client.js'
  import BodyMap from './BodyMap.svelte'

  let { ex, primary = false, figure = 'male', onOpen } = $props()

  const weights = $derived(muscleWeightsOf(ex))
  const gymExercise = $derived(inventoryByCatalog($inventory.items).get(String(ex.id)) || null)
  let photoUrl = $state(null)

  $effect(() => {
    const gymId = $inventory.gymId
    const assetId = gymExercise?.photoAssetId || gymExercise?.thumbAssetId
    photoUrl = null
    if (!gymId || !assetId) return
    let alive = true
    getMediaBlobUrl(gymId, assetId)
      .then(url => { if (alive) photoUrl = url })
      .catch(() => {})
    return () => { alive = false }
  })
</script>

<div class="item">
  <div class="row-media">
    <div class="thumb-map" aria-hidden="true">
      <BodyMap body={figure} load={weights} className="mini" />
    </div>
    {#if photoUrl}
      <img class="thumb" src={photoUrl} alt="" loading="lazy" decoding="async" />
    {/if}
  </div>
  <button type="button" class="grow item-open" onclick={() => onOpen(ex)}>
    <span class="tt {exerciseNameClass(ex)}">{exerciseNameFor(ex)}</span>
    <span class="ss">
      {t(primary ? 'Primary target' : 'Also trains')} · <span class="capitalize">{t(MUSCLE_NAME[ex.tg] || ex.tg || ex.bp)}</span> · {t(ex.eq)}
    </span>
    {#if gymExercise}
      <span class="ss inv-line">
        {gymExercise.name}{#if gymExercise.machineName} · {gymExercise.machineName}{/if}
        {#if !gymExercise.available} <span class="badge warn">No disponible</span>{/if}
      </span>
    {/if}
  </button>
  <span class="chev" aria-hidden="true">›</span>
</div>
