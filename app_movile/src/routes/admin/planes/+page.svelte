<script>
  import { money } from '../../../lib/gym.js'

  let { data, form } = $props()
</script>

<main class="page wide">
  <header class="hdr">
    <div>
      <h1>Planes</h1>
      <div class="sub">Precios y beneficios de las membresías.</div>
    </div>
  </header>

  {#if form?.message}<div class="alert ok">{form.message}</div>{/if}
  {#if form?.error}<div class="alert error">{form.error}</div>{/if}

  <section class="card">
    <h2>Nuevo plan</h2>
    <form method="POST" action="?/save" class="stack" style="margin-top:12px">
      <div class="form-row">
        <div class="field"><label for="name">Nombre</label><input id="name" class="input" name="name" required /></div>
        <div class="field"><label for="price">Precio (ARS)</label><input id="price" class="input" name="price" inputmode="decimal" required /></div>
      </div>
      <div class="field"><label for="description">Descripción</label><input id="description" class="input" name="description" /></div>
      <button class="btn primary" type="submit" style="max-width:220px">Crear plan</button>
    </form>
  </section>

  <section class="section"><h2>Planes existentes</h2></section>
  <div class="table-wrap">
    <table class="tbl">
      <thead><tr><th>Nombre</th><th>Descripción</th><th class="num">Precio</th><th>Activo</th><th></th></tr></thead>
      <tbody>
        {#each data.plans as plan}
          <tr>
            <td>
              <form id={'plan-' + plan.id} method="POST" action="?/save">
                <input type="hidden" name="id" value={plan.id} />
                <input class="input" name="name" value={plan.name} style="min-width:140px" />
              </form>
            </td>
            <td><input class="input" name="description" form={'plan-' + plan.id} value={plan.description || ''} style="min-width:220px" /></td>
            <td class="num"><input class="input" name="price" form={'plan-' + plan.id} value={(plan.price_cents / 100).toFixed(0)} inputmode="decimal" style="width:100px; text-align:right" /><div class="sub">{money(plan.price_cents)}</div></td>
            <td><input type="checkbox" name="active" form={'plan-' + plan.id} checked={!!plan.active} style="accent-color:var(--acc)" /></td>
            <td><button class="btn sm" type="submit" form={'plan-' + plan.id}>Guardar</button></td>
          </tr>
        {/each}
      </tbody>
    </table>
  </div>
</main>
