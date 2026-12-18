<script>
  import { money, dateTime, fullName, METHOD_LABEL, PAYMENT_STATUS } from '../../lib/gym.js'

  let { data } = $props()

  const stats = $derived(data.stats)
  const maxDay = $derived(Math.max(1, ...stats.last7.map(row => row.n)))
  const weekdayLabels = ['Dom', 'Lun', 'Mar', 'Mie', 'Jue', 'Vie', 'Sab']
  const maxWeekday = $derived(Math.max(1, ...stats.byWeekday.map(row => row.n)))
  const maxSlot = $derived(Math.max(1, ...stats.byHourSlot.map(row => row.n)))
  const vsPrevIncome = $derived(stats.monthIncome - stats.prevMonthIncome)
  const vsPrevExpenses = $derived(stats.monthExpenses - stats.prevMonthExpenses)
</script>

<main class="page wide">
  <header class="hdr">
    <div>
      <h1>Panel de administración</h1>
      <div class="sub">Resumen del gimnasio y accesos rápidos.</div>
    </div>
    <div class="hdr-actions">
      <a class="btn sm" href="/admin/cobros">Ver informes</a>
    </div>
  </header>

  <div class="grid">
    <div class="stat"><div class="k">Socios activos</div><div class="n">{stats.socios}</div><div class="h">{stats.newThisMonth} nuevos este mes</div></div>
    <div class="stat"><div class="k">Membresías vigentes</div><div class="n">{stats.activeMembers}</div><div class="h">{stats.expiring} por vencer (7 días)</div></div>
    <div class="stat"><div class="k">Socios vencidos</div><div class="n">{stats.expired}</div><div class="h">Sin membresía vigente</div></div>
    <div class="stat"><div class="k">Dentro del gimnasio</div><div class="n">{stats.inside}</div><div class="h">{stats.yesterdayVisits} ayer · {stats.todayVisitsCount} hoy</div></div>
  </div>

  <div class="grid" style="margin-top:12px">
    <div class="stat"><div class="k">Ingresos de hoy</div><div class="n">{money(stats.todayIncome)}</div></div>
    <div class="stat"><div class="k">Ingresos del mes</div><div class="n">{money(stats.monthIncome)}</div></div>
    <div class="stat"><div class="k">Gastos del mes</div><div class="n">{money(stats.monthExpenses)}</div></div>
    <div class="stat"><div class="k">Resultado del mes</div><div class="n" style={stats.monthNet < 0 ? 'color:var(--red)' : ''}>{money(stats.monthNet)}</div></div>
  </div>

  <div class="grid" style="margin-top:12px">
    <div class="stat"><div class="k">Bajas del mes</div><div class="n">{stats.churnedThisMonth}</div><div class="h">Socios desactivados</div></div>
    <div class="stat"><div class="k">Ingresos mes anterior</div><div class="n">{money(stats.prevMonthIncome)}</div><div class="h">{vsPrevIncome >= 0 ? '+' : ''}{money(vsPrevIncome)} vs mes actual</div></div>
    <div class="stat"><div class="k">Gastos mes anterior</div><div class="n">{money(stats.prevMonthExpenses)}</div><div class="h">{vsPrevExpenses >= 0 ? '+' : ''}{money(vsPrevExpenses)} vs mes actual</div></div>
    <div class="stat"><div class="k">Resultado mes anterior</div><div class="n">{money(stats.prevMonthNet)}</div><div class="h">Ingresos menos gastos</div></div>
  </div>

  <div class="grid two" style="margin-top:12px">
    <section class="card">
      <h2>Asistencia por dia de semana (30 dias)</h2>
      <div class="bar-list" style="margin-top:14px">
        {#each stats.byWeekday as row}
          <div class="bar-row">
            <span class="lbl">{weekdayLabels[row.weekday] || row.weekday}</span>
            <div class="progress"><i style={'width:' + Math.round(row.n / maxWeekday * 100) + '%'}></i></div>
            <span class="val">{row.n}</span>
          </div>
        {/each}
        {#if !stats.byWeekday.length}<p class="note">Sin asistencias en el periodo.</p>{/if}
      </div>
    </section>

    <section class="card">
      <h2>Asistencia por franja horaria (30 dias)</h2>
      <div class="bar-list" style="margin-top:14px">
        {#each stats.byHourSlot as row}
          <div class="bar-row">
            <span class="lbl">{String(row.slot * 3).padStart(2, '0')}-{String(row.slot * 3 + 2).padStart(2, '0')} h</span>
            <div class="progress"><i style={'width:' + Math.round(row.n / maxSlot * 100) + '%'}></i></div>
            <span class="val">{row.n}</span>
          </div>
        {/each}
        {#if !stats.byHourSlot.length}<p class="note">Sin asistencias en el periodo.</p>{/if}
      </div>
    </section>
  </div>

  <div class="grid two" style="margin-top:12px">
    <section class="card">
      <h2>Asistencia últimos 7 días</h2>
      <div class="bar-list" style="margin-top:14px">
        {#each stats.last7 as row}
          <div class="bar-row">
            <span class="lbl">{row.day.slice(8)}/{row.day.slice(5, 7)}</span>
            <div class="progress"><i style={'width:' + Math.round(row.n / maxDay * 100) + '%'}></i></div>
            <span class="val">{row.n}</span>
          </div>
        {/each}
        {#if !stats.last7.length}<p class="note">Sin asistencias en el período.</p>{/if}
      </div>
      {#if stats.peakHour != null}
        <p class="note" style="margin-top:12px">Hora pico del último mes: {String(stats.peakHour).padStart(2, '0')}:00 hs.</p>
      {/if}
    </section>

    <section class="card">
      <h2>Socios por plan</h2>
      <div class="bar-list" style="margin-top:14px">
        {#each stats.byPlan as row}
          <div class="bar-row">
            <span class="lbl">{row.name}</span>
            <div class="progress"><i style={'width:' + Math.round(row.n / Math.max(1, stats.activeMembers) * 100) + '%'}></i></div>
            <span class="val">{row.n}</span>
          </div>
        {/each}
        {#if !stats.byPlan.length}<p class="note">Todavía no hay membresías activas.</p>{/if}
      </div>
    </section>
  </div>

  <section class="card">
    <div class="row between">
      <h2>Últimos pagos</h2>
      <a class="link small" href="/admin/cobros">Ver todos</a>
    </div>
    {#if data.recent.length}
      <div class="table-wrap" style="margin-top:12px">
        <table class="tbl">
          <thead><tr><th>Fecha</th><th>Socio</th><th>Plan</th><th>Medio</th><th>Estado</th><th class="num">Monto</th></tr></thead>
          <tbody>
            {#each data.recent as payment}
              <tr>
                <td>{dateTime(payment.created_at)}</td>
                <td>{fullName(payment)}</td>
                <td>{payment.plan_name || '—'}</td>
                <td class="muted">{METHOD_LABEL[payment.method] || payment.method}</td>
                <td><span class="badge {PAYMENT_STATUS[payment.status]?.badge}">{PAYMENT_STATUS[payment.status]?.label || payment.status}</span></td>
                <td class="num">{money(payment.amount_cents)}</td>
              </tr>
            {/each}
          </tbody>
        </table>
      </div>
    {:else}
      <div class="empty" style="padding:22px">Sin pagos registrados.</div>
    {/if}
  </section>

  <section class="card">
    <h2>Últimos intentos de acceso</h2>
    <div class="table-wrap" style="margin-top:12px">
      <table class="tbl">
        <thead><tr><th>Hora</th><th>Socio</th><th>Método</th><th>Resultado</th></tr></thead>
        <tbody>
          {#each data.attempts as attempt}
            <tr>
              <td>{dateTime(attempt.at)}</td>
              <td>{attempt.first_name ? fullName(attempt) : 'Desconocido'}</td>
              <td class="muted">{attempt.method === 'facial' ? 'Facial' : 'Manual'}</td>
              <td><span class="badge {attempt.result === 'allowed' ? 'ok' : attempt.result === 'denied' ? 'bad' : ''}">{attempt.result === 'allowed' ? 'Permitido' : attempt.result === 'denied' ? 'Denegado' : 'Desconocido'}</span></td>
            </tr>
          {/each}
        </tbody>
      </table>
    </div>
  </section>

  <div class="actions" style="margin-top:16px">
    <a class="btn sm" href="/admin/socios">Gestionar socios</a>
    <a class="btn sm" href="/admin/planes">Planes</a>
    <a class="btn sm" href="/admin/gastos">Gastos</a>
    <a class="btn sm" href="/admin/managers">Managers</a>
    <a class="btn sm" href="/admin/trainers">Trainers</a>
  </div>
</main>
