<script>
  import { money, dateTime, fullName, METHOD_LABEL, PAYMENT_STATUS } from '../../../lib/gym.js'

  let { data, form } = $props()

  const summary = $derived(data.summary)
</script>

<main class="page wide">
  <header class="hdr">
    <div>
      <h1>Caja</h1>
      <div class="sub">Turno, cobros y cierre.</div>
    </div>
    {#if data.shift}<span class="badge ok">Turno abierto</span>{:else}<span class="badge">Turno cerrado</span>{/if}
  </header>

  {#if form?.message}<div class="alert ok">{form.message}</div>{/if}
  {#if form?.error}<div class="alert error">{form.error}</div>{/if}

  {#if !data.shift}
    <section class="card">
      <h2>Abrir turno de caja</h2>
      <p class="sub" style="margin-top:6px">Ingresá el efectivo inicial con el que arrancás el turno.</p>
      <form method="POST" action="?/open" class="stack" style="margin-top:14px; max-width:320px">
        <div class="field">
          <label for="opening">Efectivo inicial</label>
          <input id="opening" class="input" name="opening" inputmode="decimal" placeholder="0" required />
        </div>
        <button class="btn primary" type="submit">Abrir caja</button>
      </form>
    </section>
  {:else}
    <div class="grid">
      <div class="stat"><div class="k">Efectivo inicial</div><div class="n">{money(data.shift.opening_cents)}</div></div>
      <div class="stat"><div class="k">Cobrado en efectivo</div><div class="n">{money(summary.cash)}</div></div>
      <div class="stat"><div class="k">Efectivo esperado</div><div class="n">{money(summary.expected)}</div></div>
      <div class="stat"><div class="k">Cobros del turno</div><div class="n">{summary.approved.length}</div></div>
    </div>

    <section class="section"><h2>Registrar cobro</h2></section>
    <form method="GET" class="search-row">
      <div class="search">
        <svg viewBox="0 0 24 24" aria-hidden="true"><circle cx="11" cy="11" r="7"></circle><path d="m21 21-4.3-4.3"></path></svg>
        <input class="input" name="q" value={data.q} placeholder="Buscar socio por nombre, DNI o email" />
      </div>
      <button class="btn sm" type="submit">Buscar</button>
    </form>

    {#if data.results.length}
      <form method="POST" action="?/charge" class="card stack">
        <div class="form-row">
          <div class="field">
            <label for="userId">Socio</label>
            <select id="userId" class="input" name="userId" required>
              {#each data.results as socio}
                <option value={socio.id}>{fullName(socio)} · DNI {socio.dni || '—'}</option>
              {/each}
            </select>
          </div>
          <div class="field">
            <label for="planId">Plan</label>
            <select id="planId" class="input" name="planId" required>
              {#each data.plans as plan}
                <option value={plan.id}>{plan.name} · {money(plan.price_cents)}</option>
              {/each}
            </select>
          </div>
        </div>
        <div class="form-row">
          <div class="field">
            <label for="method">Medio de pago</label>
            <select id="method" class="input" name="method">
              <option value="cash">Efectivo</option>
              <option value="card">Tarjeta (POS)</option>
              <option value="transfer">Transferencia</option>
              <option value="other">Otro</option>
            </select>
          </div>
          <div class="field" style="align-content:end">
            <button class="btn primary" type="submit">Registrar cobro</button>
          </div>
        </div>
      </form>
    {:else if data.q}
      <div class="empty"><div class="ico">🔍</div>Sin socios para “{data.q}”.</div>
    {/if}

    <section class="section"><h2>Cobros del turno</h2></section>
    {#if summary.payments.length}
      <div class="table-wrap">
        <table class="tbl">
          <thead><tr><th>Hora</th><th>Socio</th><th>Plan</th><th>Medio</th><th>Estado</th><th class="num">Monto</th><th></th></tr></thead>
          <tbody>
            {#each summary.payments as payment}
              <tr>
                <td>{dateTime(payment.created_at)}</td>
                <td>{fullName(payment)}</td>
                <td>{payment.plan_name || '—'}</td>
                <td class="muted">{METHOD_LABEL[payment.method] || payment.method}</td>
                <td><span class="badge {PAYMENT_STATUS[payment.status]?.badge}">{PAYMENT_STATUS[payment.status]?.label || payment.status}</span></td>
                <td class="num">{money(payment.amount_cents)}</td>
                <td>
                  {#if payment.status === 'approved'}
                    <form method="POST" action="?/void" class="actions">
                      <input type="hidden" name="paymentId" value={payment.id} />
                      <input class="input" name="reason" placeholder="Motivo" required style="width:130px; padding:6px 8px" />
                      <button class="btn sm danger" type="submit">Anular</button>
                    </form>
                  {/if}
                </td>
              </tr>
            {/each}
          </tbody>
        </table>
      </div>
    {:else}
      <div class="empty"><div class="ico">💵</div>Todavía no hay cobros en este turno.</div>
    {/if}

    <section class="section"><h2>Cerrar turno</h2></section>
    <section class="card">
      <div class="dl">
        <dt>Efectivo esperado</dt><dd>{money(summary.expected)}</dd>
        <dt>Tarjeta</dt><dd>{money(summary.byMethod.card)}</dd>
        <dt>Transferencia</dt><dd>{money(summary.byMethod.transfer)}</dd>
        <dt>Otro</dt><dd>{money(summary.byMethod.other)}</dd>
      </div>
      <form method="POST" action="?/close" class="stack" style="margin-top:14px; max-width:340px">
        <div class="field">
          <label for="counted">Efectivo contado</label>
          <input id="counted" class="input" name="counted" inputmode="decimal" required />
        </div>
        <button class="btn" type="submit">Cerrar caja</button>
      </form>
      <p class="note" style="margin-top:8px">Un turno cerrado no se puede modificar. Las correcciones posteriores las hace el administrador.</p>
    </section>
  {/if}
</main>
