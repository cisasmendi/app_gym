<script module>
  let CACHE = null
  let PENDING = null

  function loadPaths () {
    if (CACHE) return Promise.resolve(CACHE)
    PENDING = PENDING || import('../lib/openGym/body-geometry.js').then(m => (CACHE = m.default))
    return PENDING
  }
</script>

<script>
  import { MUSCLES, INERT, MUSCLE_NAME, levelsOf } from '../lib/openGym/muscles.js'
  import { regionLevel } from '../lib/openGym/body-geometry-level.js'
  import { t } from '../lib/openGym/i18n.js'

  let {
    load = {},
    thresholds = undefined,
    levels: given = undefined,
    body = 'male',
    onMuscle = undefined,
    selected = undefined,
    className = '',
  } = $props()

  let paths = $state(CACHE)
  let levels = $derived(given || levelsOf(load, thresholds))
  let g = $derived(paths && (paths[body] || paths.male))

  $effect(() => {
    if (CACHE) { paths = CACHE; return }
    let alive = true
    loadPaths().then(p => { if (alive) paths = p }).catch(() => {})
    return () => { alive = false }
  })

  const isSel = slug => Array.isArray(selected) ? selected.includes(slug) : selected === slug
  const isSilent = (slug, vi) => vi === 1 && !!g?.front?.p?.[slug]?.length
  const heard = (slug, i, vi) => !!onMuscle && i === 0 && !isSilent(slug, vi)

  function activate (event, slug) {
    if (event.key !== 'Enter' && event.key !== ' ') return
    if (event.key === ' ') event.preventDefault()
    onMuscle(slug)
  }
</script>

<div class={'bodymap ' + className}>
  {#if g}
    {#each [g.front, g.back] as view, vi}
      <svg class="bm-v" viewBox={view.vb} role={onMuscle ? 'group' : 'img'}>
        {#each INERT as slug}
          {#each view.p[slug] || [] as d, i}
            <path class="bm-sil" {d} />
          {/each}
        {/each}
        {#each MUSCLES as slug}
          {#each view.p[slug] || [] as d, i}
            <!-- svelte-ignore a11y_no_noninteractive_tabindex -->
            <path
              class={'bm-m l' + regionLevel(levels, slug, view) + (isSel(slug) ? ' sel' : '')}
              {d}
              onclick={onMuscle ? () => onMuscle(slug) : undefined}
              onkeydown={heard(slug, i, vi) ? event => activate(event, slug) : undefined}
              role={heard(slug, i, vi) ? 'button' : undefined}
              tabindex={heard(slug, i, vi) ? 0 : undefined}
              aria-label={heard(slug, i, vi) ? t(MUSCLE_NAME[slug]) : undefined}
              aria-pressed={heard(slug, i, vi) ? isSel(slug) : undefined}
              aria-hidden={onMuscle && !heard(slug, i, vi) ? 'true' : undefined}
            >
              <title>{t(MUSCLE_NAME[slug])}</title>
            </path>
          {/each}
        {/each}
      </svg>
    {/each}
  {:else}
    <div class="bm-ph" aria-hidden="true"></div>
  {/if}
</div>
