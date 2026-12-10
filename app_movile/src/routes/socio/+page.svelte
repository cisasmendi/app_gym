<script>
  import { money, dateOnly, dateTime, duration, MEMBER_STATE, METHOD_LABEL, PAYMENT_STATUS, fullName } from '../../lib/gym.js'

  let { data } = $props()

  const summary = $derived(data.summary)
  const state = $derived(MEMBER_STATE[summary.code] || MEMBER_STATE.none)
  const membership = $derived(summary.membership)
  const needPhotos = $derived(data.facePhotos === 0 || data.user.status === 'pending_photos')
</script>

<main class="page">
  <header class="hdr">
    <div>
      <h1>Hola, {data.user.first_name || data.user.username}</h1>
      <div class="sub">Tu membresía y actividad en el gimnasio.</div>
    </div>
  </header>

  {#if needPhotos}
    <div class="alert warn">
      Todavía no cargaste fotos para el ingreso facial. <a class="link" href="/socio/perfil">Cargar fotos</a>
    </div>
  {/if}

  {#if !data.medicalComplete}
    <div class="alert warn">
      Completá tu historia clínica (enfermedades y medicación).
      <a class="link" href="/socio/perfil#historia-clinica">Completar ahora</a>
    </div>
  {/if}

  <section class="card">
    <div class="row between">
      <div>
        <div class="sub">Membresía</div>
        <h2>{membership?.plan_name || 'Sin plan activo'}</h2>
      </div>
      <span class="badge {state.badge}">{state.label}</span>
    </div>

    {#if membership}
      <div class="dl" style="margin-top:14px">
        <dt>Inicio</dt><dd>{dateOnly(membership.starts_on)}</dd>
        <dt>Vencimiento</dt><dd>{dateOnly(membership.ends_on)}</dd>
        <dt>Días restantes</dt><dd>{summary.daysLeft >= 0 ? summary.daysLeft : 0}</dd>
      </div>
      <div class="progress" style="margin-top:12px">
        <i style={'width:' + Math.max(4, Math.min(100, summary.daysLeft / 30 * 100)) + '%'}></i>
      </div>
      {#if summary.code === 'grace'}
        <p class="note" style="margin-top:8px">Estás dentro del período de gracia. Regularizá tu pago para seguir ingresando.</p>
      {:else if summary.code === 'expired'}
        <p class="note" style="margin-top:8px">Tu membresía venció. Renovála para volver a ingresar.</p>
      {/if}
    {:else}
      <p class="dim small" style="margin-top:10px">Todavía no tenés una membresía asignada.</p>
    {/if}

    <div class="actions" style="margin-top:14px">
      <a class="btn sm primary" href="/socio/pagos">Pagar o renovar</a>
      <a class="btn sm" href="/socio/ejercicios">Ver ejercicios</a>
      <a class="btn sm" href="/socio/asistencias">Ver asistencias</a>
    </div>
  </section>

  <div class="grid">
    <div class="stat"><div class="k">Visitas totales</div><div class="n">{data.stats.visits}</div></div>
    <div class="stat"><div class="k">Último ingreso</div><div class="n" style="font-size:1.05rem">{data.stats.lastVisit ? dateTime(data.stats.lastVisit) : '—'}</div></div>
    <div class="stat"><div class="k">Pagos aprobados</div><div class="n">{data.stats.payments}</div><div class="h">{money(data.stats.paidTotal)}</div></div>
  </div>

  <section class="section"><h2>Últimos ingresos</h2><a class="link small" href="/socio/asistencias">Ver todo</a></section>
  {#if data.recent.length}
    <div class="table-wrap">
      <table class="tbl">
        <thead><tr><th>Ingreso</th><th>Salida</th><th>Permanencia</th><th>Método</th></tr></thead>
        <tbody>
          {#each data.recent as visit}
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
    <div class="empty"><div class="ico">🚪</div>Todavía no registraste ingresos.</div>
  {/if}

  <section class="section"><h2>Últimos pagos</h2><a class="link small" href="/socio/pagos">Ver todo</a></section>
  {#if data.payments.length}
    <div class="table-wrap">
      <table class="tbl">
        <thead><tr><th>Fecha</th><th>Plan</th><th>Medio</th><th>Estado</th><th class="num">Monto</th></tr></thead>
        <tbody>
          {#each data.payments as payment}
            <tr>
              <td>{dateTime(payment.created_at)}</td>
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
    <div class="empty"><div class="ico">🧾</div>Sin pagos registrados.</div>
  {/if}
</main>
