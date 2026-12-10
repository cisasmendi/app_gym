<script>
  import { fullName, initials, dateOnly, MEMBER_STATE, USER_STATUS, money } from '../../../lib/gym.js'

  let { data, form } = $props()

  const stateOf = socio => MEMBER_STATE[socio.membership?.code] || MEMBER_STATE.none
  const statusOf = socio => USER_STATUS[socio.active ? socio.status : 'inactive'] || USER_STATUS.active
</script>

<main class="page wide">
  <header class="hdr">
    <div>
      <h1>Socios</h1>
      <div class="sub">{data.socios.length} socio(s) listados.</div>
    </div>
  </header>

  {#if form?.message}<div class="alert ok">{form.message}</div>{/if}
  {#if form?.error}<div class="alert error">{form.error}</div>{/if}

  <form method="GET" class="search-row">
    <div class="search">
      <svg viewBox="0 0 24 24" aria-hidden="true"><circle cx="11" cy="11" r="7"></circle><path d="m21 21-4.3-4.3"></path></svg>
      <input class="input" name="q" value={data.q} placeholder="Buscar por nombre, DNI o email" />
    </div>
    <button class="btn sm" type="submit">Buscar</button>
  </form>

  <section class="card">
    <h2>Alta de socio</h2>
    <form method="POST" action="?/create" class="stack" style="margin-top:12px">
      <div class="form-row">
        <div class="field"><label for="first_name">Nombre</label><input id="first_name" class="input" name="first_name" required /></div>
        <div class="field"><label for="last_name">Apellido</label><input id="last_name" class="input" name="last_name" required /></div>
      </div>
      <div class="form-row">
        <div class="field"><label for="dni">DNI</label><input id="dni" class="input" name="dni" /></div>
        <div class="field"><label for="phone">Teléfono</label><input id="phone" class="input" name="phone" /></div>
      </div>
      <div class="form-row">
        <div class="field"><label for="email">Email</label><input id="email" class="input" name="email" type="email" required /></div>
        <div class="field"><label for="password">Contraseña inicial</label><input id="password" class="input" name="password" type="text" required minlength="8" /></div>
      </div>
      <button class="btn primary" type="submit" style="max-width:240px">Crear socio</button>
    </form>
  </section>

  <section class="section"><h2>Listado</h2></section>
  {#if data.socios.length}
    <div class="table-wrap">
      <table class="tbl">
        <thead><tr><th>Socio</th><th>Membresía</th><th>Estado</th><th>Renovar</th><th></th></tr></thead>
        <tbody>
          {#each data.socios as socio}
            {@const member = stateOf(socio)}
            {@const status = statusOf(socio)}
            <tr>
              <td>
                <div class="person">
                  {#if socio.photo_path}
                    <img class="avatar sm" src={'/uploads/' + socio.photo_path} alt="" />
                  {:else}
                    <div class="avatar sm">{initials(socio)}</div>
                  {/if}
                  <div class="meta">
                    <div class="name">{fullName(socio)}</div>
                    <div class="sub">DNI {socio.dni || '—'} · {socio.email} · {socio.facePhotos} foto(s)</div>
                  </div>
                </div>
              </td>
              <td>
                {socio.membership?.membership?.plan_name || '—'}
                <div class="sub">{socio.membership?.membership ? 'Vence ' + dateOnly(socio.membership.membership.ends_on) : 'Sin plan'}</div>
              </td>
              <td>
                <span class="badge {member.badge}">{member.label}</span>
                <div style="margin-top:4px"><span class="badge {status.badge}">{status.label}</span></div>
              </td>
              <td>
                <form method="POST" action="?/grant" class="actions">
                  <input type="hidden" name="userId" value={socio.id} />
                  <select class="input" name="planId" style="width:120px; padding:6px 8px">
                    {#each data.plans as plan}<option value={plan.id}>{plan.name}</option>{/each}
                  </select>
                  <select class="input" name="method" style="width:105px; padding:6px 8px">
                    <option value="transfer">Transferencia</option>
                    <option value="other">Otro</option>
                  </select>
                  <button class="btn sm" type="submit">Renovar</button>
                </form>
                <div class="note" style="margin-top:4px">Cobros en efectivo: solo por caja de manager.</div>
              </td>
              <td>
                <form method="POST" action="?/toggle">
                  <input type="hidden" name="userId" value={socio.id} />
                  <input type="hidden" name="active" value={socio.active ? '0' : '1'} />
                  <button class="btn sm {socio.active ? 'danger' : ''}" type="submit">{socio.active ? 'Desactivar' : 'Activar'}</button>
                </form>
              </td>
            </tr>
          {/each}
        </tbody>
      </table>
    </div>
  {:else}
    <div class="empty"><div class="ico">👥</div>No hay socios que coincidan con la búsqueda.</div>
  {/if}
</main>
