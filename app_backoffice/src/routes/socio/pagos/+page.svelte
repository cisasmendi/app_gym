<script>
  import { money, dateOnly, dateTime, MEMBER_STATE, METHOD_LABEL, PAYMENT_STATUS } from '../../../lib/gym.js'

  let { data, form } = $props()

  const state = $derived(MEMBER_STATE[data.summary.code] || MEMBER_STATE.none)
  const membership = $derived(data.summary.membership)
</script>

<main class="page">
  <header class="hdr">
    <div>
      <h1>Pagos</h1>
      <div class="sub">Membresía, planes y comprobantes.</div>
    </div>
  </header>

  {#if form?.message}<div class="alert ok">{form.message}</div>{/if}
  {#if form?.error}<div class="alert error">{form.error}</div>{/if}

  <section class="card">
    <div class="row between">
      <div>
        <div class="sub">Membresía actual</div>
        <h2>{membership?.plan_name || 'Sin plan activo'}</h2>
        {#if membership}<div class="sub">Vence el {dateOnly(membership.ends_on)}</div>{/if}
      </div>
      <span class="badge {state.badge}">{state.label}</span>
    </div>
  </section>

  <section class="section"><h2>Planes disponibles</h2></section>
  <div class="grid two">
    {#each data.plans as plan}
      <div class="card">
        <div class="row between">
          <h3>{plan.name}</h3>
          <strong class="money">{money(plan.price_cents)}</strong>
        </div>
        {#if plan.description}<p class="sub" style="margin-top:6px">{plan.description}</p>{/if}
        <form method="POST" action="?/mercadopago" style="margin-top:14px">
          <input type="hidden" name="planId" value={plan.id} />
          <button class="btn primary" type="submit">Pagar con Mercado Pago</button>
        </form>
      </div>
    {/each}
  </div>

  <div class="alert" style="margin-top:12px">
    Mercado Pago está pendiente de integración. Por ahora el pago queda registrado como <strong>pendiente</strong> y no activa la membresía.
    Para pagar en el gimnasio, pedí en recepción que registren el cobro en caja.
  </div>

  <section class="section"><h2>Historial de pagos</h2></section>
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
              <td>
                <span class="badge {PAYMENT_STATUS[payment.status]?.badge}">{PAYMENT_STATUS[payment.status]?.label || payment.status}</span>
                {#if payment.status === 'voided' && payment.void_reason}<div class="sub">{payment.void_reason}</div>{/if}
              </td>
              <td class="num">{money(payment.amount_cents)}</td>
            </tr>
          {/each}
        </tbody>
      </table>
    </div>
  {:else}
    <div class="empty"><div class="ico">🧾</div>Sin pagos registrados todavía.</div>
  {/if}
</main>
