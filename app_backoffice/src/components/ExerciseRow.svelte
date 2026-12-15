<script>
  import { imgSrc } from '../lib/openGym/exercises.js'
  import { MUSCLE_NAME } from '../lib/openGym/muscles.js'
  import { t, exerciseNameFor, exerciseNameClass } from '../lib/openGym/i18n.js'

  let { ex, primary = false, figure = 'male', onOpen } = $props()
  let src = $derived(imgSrc(ex, figure))
</script>

<div class="item">
  {#if src}
    <img class="thumb" {src} alt="" loading="lazy" decoding="async"
         onerror={event => { event.currentTarget.style.visibility = 'hidden' }} />
  {/if}
  <button type="button" class="grow item-open" onclick={() => onOpen(ex)}>
    <span class="tt {exerciseNameClass(ex)}">{exerciseNameFor(ex)}</span>
    <span class="ss">
      {t(primary ? 'Primary target' : 'Also trains')} · <span class="capitalize">{t(MUSCLE_NAME[ex.tg] || ex.tg || ex.bp)}</span> · {t(ex.eq)}
    </span>
  </button>
  <span class="chev" aria-hidden="true">›</span>
</div>
