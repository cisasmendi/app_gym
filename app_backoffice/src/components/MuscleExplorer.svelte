<script>
  import { BODYPARTS, allExercises, equipmentOf, searchExercises } from '../lib/openGym/exercises.js'
  import { MUSCLES, MUSCLE_NAME, musclesOf } from '../lib/openGym/muscles.js'
  import { MUSCLE_GROUPS, groupTerm, groupOfTerm, matchesTerms, toggleTerm, shownMuscles, termsWeight } from '../lib/openGym/muscle-filter.js'
  import { t } from '../lib/openGym/i18n.js'
  import { untrack } from 'svelte'
  import BodyMap from './BodyMap.svelte'
  import ExerciseRow from './ExerciseRow.svelte'
  import ExerciseDetail from './ExerciseDetail.svelte'

  let { body = 'male', initial = null } = $props()

  const catalog = allExercises({})

  let terms = $state(untrack(() => initial ? [initial] : []))
  let match = $state('all')
  let openGroup = $state(null)
  let q = $state('')
  let bp = $state('')
  let eq = $state('')
  let shown = $state(40)
  let detail = $state(null)

  const reset = () => { eq = ''; shown = 40 }

  let counts = $derived.by(() => {
    const n = Object.fromEntries(MUSCLES.map(m => [m, 0]))
    for (const e of catalog) {
      const hit = musclesOf(e)
      for (const m in hit) if (hit[m] && m in n) n[m]++
    }
    return n
  })

  let lit = $derived(shownMuscles(terms))

  let targeted = $derived.by(() => {
    if (!terms.length) return []
    const hits = catalog.filter(e => matchesTerms(musclesOf(e), terms, match))
    if (terms.length === 1 && !groupOfTerm(terms[0])) return hits
    return hits
      .map((e, i) => [e, termsWeight(musclesOf(e), terms), i])
      .sort((a, b) => b[1] - a[1] || a[2] - b[2])
      .map(x => x[0])
  })

  let base = $derived(searchExercises(targeted.filter(e => !bp || e.bp === bp), q))
  let eqOpts = $derived(equipmentOf(base))
  let eqOn = $derived(eqOpts.includes(eq) ? eq : '')
  let exercises = $derived(eqOn ? base.filter(e => e.eq === eqOn) : base)
  let visible = $derived(exercises.slice(0, shown))
  let narrowed = $derived(!!(q.trim() || bp || eqOn || terms.length > 1))
  let selected = $derived(terms.length > 0)
  let strip = $derived(MUSCLE_GROUPS.find(g => g.id === openGroup)?.muscles || MUSCLES)
  let selectedLabel = $derived(terms.map(termName).join(match === 'all' ? ' + ' : ' / '))

  const termName = term => { const g = groupOfTerm(term); return t(g ? g.name : MUSCLE_NAME[term]) }

  function pick (muscle) {
    terms = toggleTerm(terms, muscle)
    reset()
  }

  function pickGroup (g) {
    if (g.muscles.length === 1) { pick(g.muscles[0]); return }
    const term = groupTerm(g.id)
    const on = terms.includes(term)
    terms = toggleTerm(terms, term)
    openGroup = on && openGroup === g.id ? null : g.id
    reset()
  }

  function clearAll () {
    terms = []
    openGroup = null
    reset()
  }
</script>

<div class="card">
  <BodyMap className="tappable" {body} selected={lit} onMuscle={pick} />

  <div class="chips wrap mx-groups" role="group" aria-label={t('Muscle groups')}>
    {#each MUSCLE_GROUPS as g}
      {@const single = g.muscles.length === 1}
      {@const on = single ? terms.includes(g.muscles[0]) : terms.includes(groupTerm(g.id))}
      <button type="button" class:on class="chip" aria-pressed={on}
              aria-expanded={single ? undefined : openGroup === g.id}
              onclick={() => pickGroup(g)}>
        {t(g.name)}{#if !single}<span class="mx-chev">{openGroup === g.id ? '▴' : '▾'}</span>{/if}
      </button>
    {/each}
  </div>

  <div class="chips wrap">
    {#each strip as m}
      <button type="button" class:on={terms.includes(m)} class="chip" aria-pressed={terms.includes(m)} onclick={() => pick(m)}>
        {t(MUSCLE_NAME[m])} <span class="dim">{counts[m]}</span>
      </button>
    {/each}
  </div>

  {#if terms.length > 1}
    <div class="seg">
      <button type="button" class:on={match === 'all'} onclick={() => { match = 'all'; shown = 40 }}>{t('All of them')}</button>
      <button type="button" class:on={match === 'any'} onclick={() => { match = 'any'; shown = 40 }}>{t('Any of them')}</button>
    </div>
  {/if}
</div>

{#if !selected}
  <div class="empty">
    <div class="ico">💪</div>
    {t('Choose a muscle to see exercises that train it.')}
  </div>
{:else}
  <div class="row between results-head">
    <h2 class="sec">{t('Exercises for {0}', selectedLabel)}</h2>
    <button type="button" class="btn ghost sm" onclick={clearAll}>{t('Clear selection')}</button>
  </div>

  <div class="search-row">
    <div class="search" class:has-count={narrowed}>
      <svg viewBox="0 0 24 24" aria-hidden="true"><circle cx="11" cy="11" r="7"></circle><path d="m21 21-4.3-4.3"></path></svg>
      <input class="input" placeholder={t('Search…')} bind:value={q} oninput={() => { shown = 40 }} />
      {#if narrowed}<span class="search-count">{exercises.length}</span>{/if}
      {#if q}<button type="button" class="clear" aria-label={t('Clear')} onclick={() => { q = ''; shown = 40 }}>×</button>{/if}
    </div>
  </div>

  <div class="chips wrap">
    <button type="button" class:on={!bp} class="chip" onclick={() => { bp = ''; eq = ''; shown = 40 }}>{t('All')}</button>
    {#each BODYPARTS as part}
      <button type="button" class:on={bp === part} class="chip capitalize" onclick={() => { bp = part; shown = 40 }}>{t(part)}</button>
    {/each}
  </div>

  {#if eqOpts.length > 1}
    <div class="chips wrap">
      <button type="button" class:on={!eqOn} class="chip" onclick={() => { eq = ''; shown = 40 }}>{t('Any equipment')}</button>
      {#each eqOpts as option}
        <button type="button" class:on={eqOn === option} class="chip" onclick={() => { eq = option; shown = 40 }}>{t(option)}</button>
      {/each}
    </div>
  {/if}

  <div class="list">
    {#each visible as e (e.id)}
      {@const primary = lit.some(m => musclesOf(e)[m] === 1)}
      <ExerciseRow ex={e} {primary} figure={body} onOpen={ex => { detail = ex }} />
    {/each}
    {#if exercises.length === 0}
      <div class="empty"><div class="ico">🔍</div>{t('No match')}</div>
    {/if}
  </div>

  {#if exercises.length > shown}
    <div class="more"><button type="button" class="btn" onclick={() => { shown += 40 }}>{t('Show more')}</button></div>
  {/if}
{/if}

{#if detail}
  <ExerciseDetail ex={detail} figure={body} onclose={() => { detail = null }} />
{/if}
