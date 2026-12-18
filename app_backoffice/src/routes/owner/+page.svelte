<script>
  import { money, dateOnly } from '../../lib/gym.js'

  let { data, form } = $props()

  const summary = $derived(data.summary || {})
  const mp = $derived(data.mp || { connected: false })
  const sub = $derived(data.subscription || { subscribed: false })
</script>

<main class="page wide">
  <header class="hdr">
    <div>
      <h1>Mis sedes</h1>
      <div class="sub">Consolidado del mes, Mercado Pago y suscripción SaaS.</div>
    </div>
  </header>

  {#if form?.message}<div class="alert ok">{form.message}</div>{/if}
  {#if form?.error}<div class="alert error">{form.error}</div>{/if}

  <div class="grid">
    <div class="stat"><div class="k">Sedes</div><div class="n">{summary.gyms ?? data.gyms.length}</div></div>
    <div class="stat"><div class="k">Socios activos</div><div class="n">{summary.socios ?? 0}</div></div>
    <div class="stat"><div class="k">Ingresos del mes</div><div class="n">{money(summary.monthIncomeCents)}</div></div>
    <div class="stat"><div class="k">Gastos del mes</div><div class="n">{money(summary.monthExpensesCents)}</div></div>
  </div>

  <section class="section"><h2>Sedes</h2></section>
  <div class="table-wrap">
    <table class="tbl">
      <thead><tr><th>Nombre</th><th>Slug</th><th class="num">Socios</th><th class="num">Membresías</th><th class="num">Dentro</th><th>Activa</th></tr></thead>
      <tbody>
        {#each data.gyms as gym}
          <tr>
            <td>{gym.name}</td>
            <td><code>{gym.slug}</code></td>
            <td class="num">{gym.socios}</td>
            <td class="num">{gym.activeMemberships}</td>
            <td class="num">{gym.inside}</td>
            <td><span class="badge" class:info={gym.active} class:warn={!gym.active}>{gym.active ? 'Sí' : 'No'}</span></td>
          </tr>
        {/each}
      </tbody>
    </table>
  </div>

  <div class="grid two" style="margin-top:12px">
    <section class="card">
      <h2>Nueva sede</h2>
      <form method="POST" action="?/createGym" class="stack" style="margin-top:12px">
        <div class="form-row">
          <div class="field"><label for="name">Nombre</label><input id="name" class="input" name="name" required /></div>
          <div class="field"><label for="slug">Slug</label><input id="slug" class="input" name="slug" placeholder="mi-sede" required /></div>
        </div>
        <div class="form-row">
          <div class="field"><label for="timezone">Zona horaria</label><input id="timezone" class="input" name="timezone" placeholder="America/Argentina/Buenos_Aires" /></div>
          <div class="field"><label for="currency">Moneda</label><input id="currency" class="input" name="currency" placeholder="ARS" /></div>
          <div class="field"><label for="grace_days">Días de gracia</label><input id="grace_days" class="input" name="grace_days" inputmode="numeric" placeholder="3" /></div>
        </div>
        <div class="field"><label for="address">Dirección</label><input id="address" class="input" name="address" /></div>
        <button class="btn primary" type="submit" style="max-width:220px">Crear sede</button>
      </form>
    </section>

    <section class="card">
      <h2>Mercado Pago</h2>
      {#if mp.connected}
        <div class="stack" style="margin-top:12px">
          <div class="small">Usuario MP: <code>{mp.mpUserId || '—'}</code></div>
          <div class="small">Modo: <span class="badge" class:info={mp.liveMode} class:warn={!mp.liveMode}>{mp.liveMode ? 'Producción' : 'Prueba'}</span></div>
          <div class="small dim">Conectado {dateOnly(mp.connectedAt)}</div>
          <form method="POST" action="?/disconnectMp">
            <button class="btn sm" type="submit">Desconectar</button>
          </form>
        </div>
      {:else}
        <form method="POST" action="?/oauthMp" style="margin-top:12px">
          <button class="btn primary" type="submit">Conectar con Mercado Pago (OAuth)</button>
        </form>
        <p class="note" style="margin-top:8px">O si preferís cargar las credenciales manualmente:</p>
        <form method="POST" action="?/connectMp" class="stack" style="margin-top:8px">
          <div class="field"><label for="access_token">Access Token</label><input id="access_token" class="input" name="access_token" required /></div>
          <div class="field"><label for="refresh_token">Refresh Token</label><input id="refresh_token" class="input" name="refresh_token" /></div>
          <div class="field"><label for="mp_user_id">Usuario MP</label><input id="mp_user_id" class="input" name="mp_user_id" /></div>
          <label class="small"><input type="checkbox" name="live_mode" style="accent-color:var(--acc)" /> Modo producción</label>
          <button class="btn primary" type="submit" style="max-width:220px">Conectar</button>
        </form>
      {/if}
    </section>
  </div>

  <div class="grid two" style="margin-top:12px">
    <section class="card">
      <h2>Suscripción SaaS</h2>
      {#if sub.subscribed}
        <div class="small" style="margin-top:12px">Plan: <strong>{sub.planName}</strong> · {money(sub.priceCents)}</div>
        <div class="small">Estado: <span class="badge info">{sub.status}</span></div>
        <div class="small dim">Próximo cobro {dateOnly(sub.nextBillingAt)}</div>
      {:else}
        <div class="small dim" style="margin-top:12px">Sin suscripción activa.</div>
      {/if}
      <form method="POST" action="?/subscribe" class="stack" style="margin-top:12px">
        <div class="field">
          <label for="saas_plan_id">Plan</label>
          <select id="saas_plan_id" class="input" name="saas_plan_id" required>
            {#each data.plans as plan}
              <option value={plan.id}>{plan.name} — {money(plan.priceCents)}</option>
            {/each}
          </select>
        </div>
        <div class="field"><label for="mp_subscription_id">ID suscripción MP (opcional)</label><input id="mp_subscription_id" class="input" name="mp_subscription_id" /></div>
        <button class="btn primary" type="submit" style="max-width:220px">Guardar suscripción</button>
      </form>
    </section>

    <section class="card">
      <h2>Pagos SaaS</h2>
      <div class="table-wrap" style="margin-top:12px">
        <table class="tbl">
          <thead><tr><th>Fecha</th><th class="num">Monto</th><th>Estado</th><th>Ref</th></tr></thead>
          <tbody>
            {#each data.payments as payment}
              <tr>
                <td>{dateOnly(payment.createdAt)}</td>
                <td class="num">{money(payment.amountCents)}</td>
                <td>{payment.status}</td>
                <td><code>{payment.providerRef || '—'}</code></td>
              </tr>
            {:else}
              <tr><td colspan="4" class="dim">Sin pagos.</td></tr>
            {/each}
          </tbody>
        </table>
      </div>
    </section>
  </div>
</main>
