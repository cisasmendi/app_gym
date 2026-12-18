<script>
  import { onMount } from 'svelte'
  import { auth } from '../../../lib/stores/auth.js'
  import { apiGet, apiPost } from '../../../lib/api/client.js'
  import {
    money, dateOnly, dateTime, MEMBER_STATE, METHOD_LABEL, PAYMENT_STATUS,
  } from '../../../lib/gym.js'

  let loading = $state(true)
  let error = $state('')
  let notice = $state('')
  let data = $state(null)
  let payingPlanId = $state(null)

  const member = $derived(data?.member)
  const membership = $derived(member?.membership || null)
  const state = $derived(MEMBER_STATE[member?.state] || MEMBER_STATE.none)

  async function load () {
    const gymId = $auth.activeGymId
    const userId = $auth.user?.userId
    if (!gymId || !userId) return
    loading = true
    error = ''
    try {
      const [plansRes, paymentsRes, memberRes] = await Promise.all([
        apiGet(`/gyms/${gymId}/plans`),
        apiGet(`/gyms/${gymId}/payments?userId=${userId}&limit=100`),
        apiGet(`/gyms/${gymId}/members/${userId}`),
      ])
      data = {
        plans: plansRes?.items || [],
        payments: paymentsRes?.items || [],
        approvedCents: paymentsRes?.approvedCents || 0,
        member: memberRes,
      }
    } catch (err) {
      error = err?.message || 'No se pudieron cargar los pagos.'
    } finally {
      loading = false
    }
  }

  async function payWithMercadoPago (plan) {
    const gymId = $auth.activeGymId
    const userId = $auth.user?.userId
    if (!gymId || !userId || payingPlanId) return
    error = ''
    notice = ''
    payingPlanId = plan.id
    try {
      const pending = await apiPost(`/gyms/${gymId}/memberships`, {
        userId,
        planId: plan.id,
        method: 'mercadopago',
        status: 'pending',
      })
      if (!pending?.paymentId) throw new Error('No se pudo crear el pago pendiente.')
      const pref = await apiPost(`/gyms/${gymId}/payments/${pending.paymentId}/mercadopago/preference`, {})
      if (!pref?.initPoint) throw new Error('Mercado Pago no devolvió la URL de pago.')
      notice = 'Redirigiendo a Mercado Pago…'
      window.location.href = pref.initPoint
    } catch (err) {
      error = err?.message || 'No se pudo iniciar el pago con Mercado Pago.'
      payingPlanId = null
    }
  }

  onMount(() => {
    load()
  })
</script>

<main class="page">
  <header class="hdr">
    <div>
      <h1>Pagos</h1>
      <div class="sub">Membresía, planes y comprobantes.</div>
    </div>
  </header>

  {#if notice}<div class="alert ok">{notice}</div>{/if}
  {#if error}<div class="alert error">{error}</div>{/if}

  {#if loading}
    <div class="empty">Cargando pagos…</div>
  {:else if error}
    <div class="alert error">{error}</div>
    <button class="btn sm" type="button" onclick={load}>Reintentar</button>
  {:else if data}
    <section class="card">
      <div class="row between">
        <div>
          <div class="sub">Membresía actual</div>
          <h2>{membership?.planName || 'Sin plan activo'}</h2>
          {#if membership}<div class="sub">Vence el {dateOnly(membership.endsOn)}</div>{/if}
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
            <strong class="money">{money(plan.priceCents)}</strong>
          </div>
          {#if plan.description}<p class="sub" style="margin-top:6px">{plan.description}</p>{/if}
          <button class="btn primary sm" style="margin-top:10px" type="button"
                  disabled={payingPlanId === plan.id}
                  onclick={() => payWithMercadoPago(plan)}>
            {payingPlanId === plan.id ? 'Iniciando…' : 'Pagar con Mercado Pago'}
          </button>
        </div>
      {/each}
    </div>

    <div class="alert" style="margin-top:12px">
      El pago se confirma por webhook de Mercado Pago; al aprobarse, la membresía se activa o se
      extiende automáticamente. Si la sede no tiene Mercado Pago conectado, acercate a recepción.
    </div>

    <section class="section"><h2>Historial de pagos</h2></section>
    {#if data.payments.length}
      <div class="table-wrap">
        <table class="tbl">
          <thead><tr><th>Fecha</th><th>Plan</th><th>Medio</th><th>Estado</th><th class="num">Monto</th></tr></thead>
          <tbody>
            {#each data.payments as payment}
              <tr>
                <td>{dateTime(payment.createdAt)}</td>
                <td>{payment.planName || '—'}</td>
                <td class="muted">{METHOD_LABEL[payment.method] || payment.method}</td>
                <td>
                  <span class="badge {PAYMENT_STATUS[payment.status]?.badge}">{PAYMENT_STATUS[payment.status]?.label || payment.status}</span>
                  {#if payment.status === 'voided' && payment.voidReason}<div class="sub">{payment.voidReason}</div>{/if}
                </td>
                <td class="num">{money(payment.amountCents)}</td>
              </tr>
            {/each}
          </tbody>
        </table>
      </div>
    {:else}
      <div class="empty">Sin pagos registrados todavía.</div>
    {/if}

    {#if data.member?.history?.length}
      <section class="section"><h2>Historial de membresías</h2></section>
      <div class="table-wrap">
        <table class="tbl">
          <thead><tr><th>Plan</th><th>Inicio</th><th>Vencimiento</th><th>Estado</th></tr></thead>
          <tbody>
            {#each data.member.history as item}
              <tr>
                <td>{item.planName}</td>
                <td>{dateOnly(item.startsOn)}</td>
                <td>{dateOnly(item.endsOn)}</td>
                <td><span class="badge {item.status === 'active' ? 'ok' : item.status === 'voided' ? 'bad' : ''}">{item.status}</span></td>
              </tr>
            {/each}
          </tbody>
        </table>
      </div>
    {/if}
  {/if}
</main>
