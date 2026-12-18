<script>
  import { money, dateTime } from '../../../lib/gym.js'

  let { data, form } = $props()
</script>

<main class="page wide">
  <header class="hdr">
    <div>
      <h1>Caja — turnos</h1>
      <div class="sub">Los turnos cerrados son inmutables; como administrador podés corregirlos con motivo obligatorio (HU-14).</div>
    </div>
  </header>

  {#if form?.message}<div class="alert ok">{form.message}</div>{/if}
  {#if form?.error}<div class="alert error">{form.error}</div>{/if}

  {#if data.shifts.length}
    <div class="table-wrap">
      <table class="tbl">
        <thead>
          <tr>
            <th>Turno</th><th>Manager</th><th>Apertura</th><th>Cierre</th>
            <th class="num">Inicial</th><th class="num">Esperado</th><th class="num">Contado</th>
            <th class="num">Diferencia</th><th>Estado</th><th>Corrección</th>
          </tr>
        </thead>
        <tbody>
          {#each data.shifts as shift}
            <tr>
              <td class="muted">#{shift.id}</td>
              <td>{shift.manager_name}</td>
              <td class="muted">{dateTime(shift.opened_at)}</td>
              <td class="muted">{shift.closed_at ? dateTime(shift.closed_at) : '—'}</td>
              <td class="num">{money(shift.opening_cents)}</td>
              <td class="num">{shift.expected_cents != null ? money(shift.expected_cents) : '—'}</td>
              <td class="num">{shift.counted_cents != null ? money(shift.counted_cents) : '—'}</td>
              <td class="num">
                {#if shift.difference_cents != null}
                  <span class:dim={shift.difference_cents === 0}>{money(shift.difference_cents)}</span>
                {:else}—{/if}
              </td>
              <td><span class="badge" class:info={shift.status === 'open'}>{shift.status === 'open' ? 'Abierto' : 'Cerrado'}</span></td>
              <td>
                {#if shift.status === 'closed'}
                  <form method="POST" action="?/correct" class="actions">
                    <input type="hidden" name="shiftId" value={shift.id} />
                    <input class="input" name="counted" placeholder="Contado (ARS)" required style="width:110px; padding:6px 8px" />
                    <input class="input" name="reason" placeholder="Motivo obligatorio" required style="width:170px; padding:6px 8px" />
                    <button class="btn sm" type="submit">Corregir</button>
                  </form>
                  {#if shift.notes}<div class="sub" style="margin-top:4px; max-width:320px">{shift.notes}</div>{/if}
                {:else}
                  <span class="muted">—</span>
                {/if}
              </td>
            </tr>
          {/each}
        </tbody>
      </table>
    </div>
  {:else}
    <div class="empty"><div class="ico">💵</div>No hay turnos de caja registrados.</div>
  {/if}
</main>
