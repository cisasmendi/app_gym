<script>
  import { money, dateTime, fullName, METHOD_LABEL, PAYMENT_STATUS } from '../../../lib/gym.js'

  let { data, form } = $props()

  const report = $derived(data.report)
  const methods = $derived(Object.entries(report.byMethod).filter(([, total]) => total > 0))
  const managers = $derived(Object.values(report.byManager).sort((a, b) => b.total - a.total))
</script>

<main class="page wide">
  <header class="hdr">
    <div>
      <h1>Cobros e ingresos</h1>
      <div class="sub">Informe por período, medio de pago y manager.</div>
    </div>
    <div class="hdr-actions">
      <a class="btn sm" href={`/api/reports/export?report=income&format=csv&from=${data.from}&to=${data.to}`}>Exportar CSV</a>
      <a class="btn sm" href={`/api/reports/export?report=income&format=pdf&from=${data.from}&to=${data.to}`}>Exportar PDF</a>
    </div>
  </header>

  {#if form?.message}<div class="alert ok">{form.message}</div>{/if}
  {#if form?.error}<div class="alert error">{form.error}</div>{/if}

  <form method="GET" class="card">
    <div class="form-row">
      <div class="field"><label for="from">Desde</label><input id="from" class="input" type="date" name="from" value={data.from} /></div>
      <div class="field"><label for="to">Hasta</label><input id="to" class="input" type="date" name="to" value={data.to} /></div>
    </div>
    <button class="btn sm" type="submit" style="margin-top:10px">Aplicar</button>
  </form>

  <div class="grid">
    <div class="stat"><div class="k">Ingresos aprobados</div><div class="n">{money(report.approvedTotal)}</div></div>
    <div class="stat"><div class="k">Anulado</div><div class="n">{money(report.voidedTotal)}</div></div>
    <div class="stat"><div class="k">Pendiente (MP)</div><div class="n">{money(report.pendingTotal)}</div></div>
    <div class="stat"><div class="k">Pagos</div><div class="n">{report.rows.length}</div></div>
  </div>

  <div class="grid two" style="margin-top:12px">
    <section class="card">
      <h2>Por medio de pago</h2>
      <div class="dl" style="margin-top:12px">
        {#each methods as [method, total]}
          <dt>{METHOD_LABEL[method] || method}</dt><dd>{money(total)}</dd>
        {/each}
        {#if !methods.length}<p class="note">Sin ingresos aprobados en el período.</p>{/if}
      </div>
    </section>
    <section class="card">
      <h2>Por manager</h2>
      <div class="dl" style="margin-top:12px">
        {#each managers as manager}
          <dt>{manager.label} <span class="muted">({manager.count})</span></dt><dd>{money(manager.total)}</dd>
        {/each}
        {#if !managers.length}<p class="note">Sin cobros en el período.</p>{/if}
      </div>
    </section>
  </div>

  <section class="section"><h2>Detalle</h2></section>
  {#if report.rows.length}
    <div class="table-wrap">
      <table class="tbl">
        <thead><tr><th>Fecha</th><th>Socio</th><th>Plan</th><th>Medio</th><th>Manager</th><th>Estado</th><th class="num">Monto</th><th></th></tr></thead>
        <tbody>
          {#each report.rows as payment}
            <tr>
              <td>{dateTime(payment.created_at)}</td>
              <td>{fullName(payment)}<div class="sub">{payment.dni || ''}</div></td>
              <td>{payment.plan_name || '—'}</td>
              <td class="muted">{METHOD_LABEL[payment.method] || payment.method}</td>
              <td class="muted">{payment.created_by ? `${payment.manager_first || ''} ${payment.manager_last || ''}`.trim() : 'Sistema'}</td>
              <td>
                <span class="badge {PAYMENT_STATUS[payment.status]?.badge}">{PAYMENT_STATUS[payment.status]?.label || payment.status}</span>
                {#if payment.void_reason}<div class="sub">{payment.void_reason}</div>{/if}
              </td>
              <td class="num">{money(payment.amount_cents)}</td>
              <td>
                {#if payment.status === 'approved'}
                  <form method="POST" action="?/void" class="actions">
                    <input type="hidden" name="paymentId" value={payment.id} />
                    <input class="input" name="reason" placeholder="Motivo" required style="width:120px; padding:6px 8px" />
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
    <div class="empty"><div class="ico">📊</div>No hay pagos en el período seleccionado.</div>
  {/if}
</main>
