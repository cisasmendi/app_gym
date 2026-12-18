<script>
  import { money, dateOnly } from '../../../lib/gym.js'

  let { data, form } = $props()
</script>

<main class="page wide">
  <header class="hdr">
    <div>
      <h1>Gastos</h1>
      <div class="sub">Costos del gimnasio y gastos recurrentes.</div>
    </div>
    <div class="hdr-actions">
      <a class="btn sm" href={`/api/reports/export?report=expenses&format=csv&from=${data.from}&to=${data.to}`}>Exportar CSV</a>
      <a class="btn sm" href={`/api/reports/export?report=expenses&format=pdf&from=${data.from}&to=${data.to}`}>Exportar PDF</a>
      <form method="POST" action="?/generate"><button class="btn sm" type="submit">Generar recurrentes del mes</button></form>
    </div>
  </header>

  {#if form?.message}<div class="alert ok">{form.message}</div>{/if}
  {#if form?.error}<div class="alert error">{form.error}</div>{/if}

  {#if data.pending?.items?.length}
    <div class="alert warn">
      HU-25: hay {data.pending.items.length} gasto(s) recurrente(s) con vencimiento hasta el día
      {data.pending.dayOfMonth} sin cargar en {data.pending.month}:
      {data.pending.items.map(item => `${item.description} (día ${item.day_of_month})`).join(', ')}.
      Usá "Generar recurrentes del mes" para registrarlos.
    </div>
  {/if}

  <form method="GET" class="card">
    <div class="form-row">
      <div class="field"><label for="from">Desde</label><input id="from" class="input" type="date" name="from" value={data.from} /></div>
      <div class="field"><label for="to">Hasta</label><input id="to" class="input" type="date" name="to" value={data.to} /></div>
    </div>
    <button class="btn sm" type="submit" style="margin-top:10px">Aplicar</button>
  </form>

  <div class="grid">
    <div class="stat"><div class="k">Total gastos del período</div><div class="n">{money(data.total)}</div></div>
    <div class="stat"><div class="k">Registros</div><div class="n">{data.expenses.length}</div></div>
    <div class="stat"><div class="k">Recurrentes activos</div><div class="n">{data.recurring.length}</div></div>
  </div>

  <div class="grid two" style="margin-top:12px">
    <section class="card">
      <h2>Registrar gasto</h2>
      <form method="POST" action="?/create" enctype="multipart/form-data" class="stack" style="margin-top:12px">
        <div class="form-row">
          <div class="field">
            <label for="category_id">Categoría</label>
            <select id="category_id" class="input" name="category_id">
              {#each data.categories as category}<option value={category.id}>{category.name}</option>{/each}
            </select>
          </div>
          <div class="field"><label for="expense_date">Fecha</label><input id="expense_date" class="input" type="date" name="expense_date" value={data.today} /></div>
        </div>
        <div class="field"><label for="description">Descripción</label><input id="description" class="input" name="description" required /></div>
        <div class="form-row">
          <div class="field"><label for="amount">Monto (ARS)</label><input id="amount" class="input" name="amount" inputmode="decimal" required /></div>
          <div class="field"><label for="supplier">Proveedor</label><input id="supplier" class="input" name="supplier" /></div>
        </div>
        <div class="field">
          <label for="method">Medio de pago</label>
          <select id="method" class="input" name="method">
            <option value="cash">Efectivo</option>
            <option value="transfer">Transferencia</option>
            <option value="card">Tarjeta</option>
            <option value="other">Otro</option>
          </select>
        </div>
        <div class="field">
          <label for="invoice">Factura (foto o PDF, máx. 5 MB)</label>
          <input id="invoice" class="input" type="file" name="invoice" accept="application/pdf,image/jpeg,image/png,image/webp" />
        </div>
        <button class="btn primary" type="submit">Guardar gasto</button>
      </form>
    </section>

    <section class="card">
      <h2>Nueva categoría</h2>
      <form method="POST" action="?/category" class="actions" style="margin-top:12px">
        <input class="input" name="name" placeholder="Ej. Seguros" required style="flex:1" />
        <button class="btn sm" type="submit">Agregar</button>
      </form>
      <div class="tag-row" style="margin-top:12px">
        {#each data.categories as category}<span class="tag">{category.name}</span>{/each}
      </div>

      <h2 style="margin-top:20px">Gasto recurrente</h2>
      <form method="POST" action="?/recurring" class="stack" style="margin-top:12px">
        <div class="field"><label for="r_description">Descripción</label><input id="r_description" class="input" name="description" required /></div>
        <div class="form-row">
          <div class="field"><label for="r_amount">Monto (ARS)</label><input id="r_amount" class="input" name="amount" inputmode="decimal" required /></div>
          <div class="field"><label for="day_of_month">Día del mes</label><input id="day_of_month" class="input" type="number" name="day_of_month" min="1" max="28" value="1" /></div>
        </div>
        <div class="form-row">
          <div class="field">
            <label for="r_category">Categoría</label>
            <select id="r_category" class="input" name="category_id">
              {#each data.categories as category}<option value={category.id}>{category.name}</option>{/each}
            </select>
          </div>
          <div class="field"><label for="r_supplier">Proveedor</label><input id="r_supplier" class="input" name="supplier" /></div>
        </div>
        <button class="btn" type="submit">Crear recurrente</button>
      </form>
    </section>
  </div>

  {#if data.recurring.length}
    <section class="section"><h2>Recurrentes</h2></section>
    <div class="table-wrap">
      <table class="tbl">
        <thead><tr><th>Descripción</th><th>Categoría</th><th>Día</th><th class="num">Monto</th></tr></thead>
        <tbody>
          {#each data.recurring as item}
            <tr>
              <td>{item.description}</td>
              <td class="muted">{item.category_name || '—'}</td>
              <td>{item.day_of_month}</td>
              <td class="num">{money(item.amount_cents)}</td>
            </tr>
          {/each}
        </tbody>
      </table>
    </div>
  {/if}

  <section class="section"><h2>Gastos del período</h2></section>
  {#if data.expenses.length}
    <div class="table-wrap">
      <table class="tbl">
        <thead><tr><th>Fecha</th><th>Categoría</th><th>Descripción</th><th>Proveedor</th><th>Registró</th><th>Factura</th><th class="num">Monto</th></tr></thead>
        <tbody>
          {#each data.expenses as expense}
            <tr>
              <td>{dateOnly(expense.expense_date)}</td>
              <td class="muted">{expense.category_name || '—'}</td>
              <td>{expense.description}</td>
              <td class="muted">{expense.supplier || '—'}</td>
              <td class="muted">{expense.admin_first ? `${expense.admin_first} ${expense.admin_last || ''}`.trim() : '—'}</td>
              <td>
                {#if expense.invoice_path}
                  <a class="link" href={expense.invoice_path} target="_blank" rel="noreferrer">Ver factura</a>
                {:else}
                  <span class="muted">—</span>
                {/if}
              </td>
              <td class="num">{money(expense.amount_cents)}</td>
            </tr>
          {/each}
        </tbody>
      </table>
    </div>
  {:else}
    <div class="empty"><div class="ico">📉</div>No hay gastos en el período.</div>
  {/if}
</main>
