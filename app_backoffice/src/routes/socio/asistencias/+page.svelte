<script>
  import { dateTime, duration } from '../../../lib/gym.js'

  let { data } = $props()

  const ranges = [
    { id: 'week', label: 'Última semana' },
    { id: 'month', label: 'Este mes' },
    { id: 'all', label: 'Todo' },
  ]

  const totalMinutes = $derived(
    data.visits.reduce((sum, visit) => {
      if (!visit.check_out_at) return sum
      return sum + (new Date(visit.check_out_at) - new Date(visit.check_in_at)) / 60000
    }, 0)
  )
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
      <a class="chip" class:on={data.range === item.id} href={'/socio/asistencias?range=' + item.id}>{item.label}</a>
    {/each}
  </div>

  <div class="grid" style="margin-top:12px">
    <div class="stat"><div class="k">Visitas en el período</div><div class="n">{data.visits.length}</div></div>
    <div class="stat"><div class="k">Tiempo acumulado</div><div class="n">{Math.round(totalMinutes / 60)} h</div></div>
  </div>

  <section class="section"><h2>Registros</h2></section>
  {#if data.visits.length}
    <div class="table-wrap">
      <table class="tbl">
        <thead><tr><th>Ingreso</th><th>Salida</th><th>Permanencia</th><th>Método</th></tr></thead>
        <tbody>
          {#each data.visits as visit}
            <tr>
              <td>{dateTime(visit.check_in_at)}</td>
              <td>{visit.check_out_at ? dateTime(visit.check_out_at) : 'Dentro'}</td>
              <td>{duration(visit.check_in_at, visit.check_out_at)}</td>
              <td class="muted">{visit.method_in === 'facial' ? 'Facial' : 'Manual'}</td>
            </tr>
          {/each}
        </tbody>
      </table>
    </div>
  {:else}
    <div class="empty"><div class="ico">📅</div>No hay asistencias en este período.</div>
  {/if}
</main>
