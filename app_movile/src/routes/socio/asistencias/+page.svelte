<script>
  import { onMount } from 'svelte'
  import { auth } from '../../../lib/stores/auth.js'
  import { apiGet } from '../../../lib/api/client.js'
  import { dateTime, duration } from '../../../lib/gym.js'

  const ranges = [
    { id: 'week', label: 'Última semana' },
    { id: 'month', label: 'Este mes' },
    { id: 'all', label: 'Todo' },
  ]

  let range = $state('week')
  let loading = $state(true)
  let error = $state('')
  let visits = $state([])

  function localToday () {
    const d = new Date()
    const y = d.getFullYear()
    const m = String(d.getMonth() + 1).padStart(2, '0')
    const day = String(d.getDate()).padStart(2, '0')
    return `${y}-${m}-${day}`
  }

  function addDays (isoDate, days) {
    const d = new Date(isoDate + 'T12:00:00')
    d.setDate(d.getDate() + days)
    const y = d.getFullYear()
    const m = String(d.getMonth() + 1).padStart(2, '0')
    const day = String(d.getDate()).padStart(2, '0')
    return `${y}-${m}-${day}`
  }

  async function load () {
    const gymId = $auth.activeGymId
    const userId = $auth.user?.userId
    if (!gymId || !userId) return
    loading = true
    error = ''
    try {
      const today = localToday()
      const from = range === 'month' ? today.slice(0, 7) + '-01'
        : range === 'week' ? addDays(today, -6) : ''
      const query = new URLSearchParams({ limit: '500' })
      if (from) query.set('from', from)
      const res = await apiGet(`/gyms/${gymId}/attendance/members/${userId}?${query}`)
      visits = res?.items || []
    } catch (err) {
      error = err?.message || 'No se pudieron cargar las asistencias.'
    } finally {
      loading = false
    }
  }

  function selectRange (next) {
    range = next
    load()
  }

  const totalMinutes = $derived(visits.reduce((sum, visit) => {
    if (!visit.checkOutAt) return sum
    return sum + (new Date(visit.checkOutAt) - new Date(visit.checkInAt)) / 60000
  }, 0))

  onMount(() => {
    load()
  })
</script>

<main class="page">
  <header class="hdr">
    <div>
      <h1>Asistencias</h1>
      <div class="sub">Historial de ingresos y salidas.</div>
    </div>
  </header>

  <div class="chips wrap" role="group" aria-label="Período">
    {#each ranges as item}
      <button type="button" class="chip" class:on={range === item.id} onclick={() => selectRange(item.id)}>{item.label}</button>
    {/each}
  </div>

  <div class="grid" style="margin-top:12px">
    <div class="stat"><div class="k">Visitas en el período</div><div class="n">{visits.length}</div></div>
    <div class="stat"><div class="k">Tiempo acumulado</div><div class="n">{Math.round(totalMinutes / 60)} h</div></div>
  </div>

  <section class="section"><h2>Registros</h2></section>
  {#if loading}
    <div class="empty">Cargando asistencias…</div>
  {:else if error}
    <div class="alert error">{error}</div>
  {:else if visits.length}
    <div class="table-wrap">
      <table class="tbl">
        <thead><tr><th>Ingreso</th><th>Salida</th><th>Permanencia</th><th>Método</th></tr></thead>
        <tbody>
          {#each visits as visit}
            <tr>
              <td>{dateTime(visit.checkInAt)}</td>
              <td>{visit.checkOutAt ? dateTime(visit.checkOutAt) : 'Dentro'}</td>
              <td>{duration(visit.checkInAt, visit.checkOutAt)}</td>
              <td class="muted">{visit.methodIn === 'facial' ? 'Facial' : 'Manual'}</td>
            </tr>
          {/each}
        </tbody>
      </table>
    </div>
  {:else}
    <div class="empty">No hay asistencias en este período.</div>
  {/if}
</main>
