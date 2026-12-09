<script>
  import { dateTime, timeOnly, duration, fullName, initials, MEMBER_STATE } from '../../lib/gym.js'

  let { data, form } = $props()

  const stateOf = socio => MEMBER_STATE[socio.membership?.code] || MEMBER_STATE.none
  const insideIds = $derived(new Set(data.inside.map(row => row.user_id)))
</script>

<main class="page wide">
  <header class="hdr">
    <div>
      <h1>Panel de acceso</h1>
      <div class="sub">Control de ingresos y personas dentro del gimnasio.</div>
    </div>
    <div class="hdr-actions">
      <a class="btn sm" href="/manager/caja">{data.shift ? 'Caja abierta' : 'Abrir caja'}</a>
    </div>
  </header>

  {#if form?.message}<div class="alert ok">{form.message}</div>{/if}
  {#if form?.error}<div class="alert error">{form.error}</div>{/if}

  <div class="grid">
    <div class="stat"><div class="k">Personas dentro</div><div class="n">{data.inside.length}</div></div>
    <div class="stat"><div class="k">Ingresos hoy</div><div class="n">{data.today.length}</div></div>
    <div class="stat"><div class="k">Turno de caja</div><div class="n" style="font-size:1.05rem">{data.shift ? 'Abierto' : 'Cerrado'}</div><div class="h">{data.shift ? dateTime(data.shift.opened_at) : 'Abrí caja para cobrar'}</div></div>
  </div>

  <section class="section"><h2>Buscar socio</h2></section>
  <form method="GET" class="search-row">
    <div class="search">
      <svg viewBox="0 0 24 24" aria-hidden="true"><circle cx="11" cy="11" r="7"></circle><path d="m21 21-4.3-4.3"></path></svg>
      <input class="input" name="q" value={data.q} placeholder="Nombre, apellido, DNI o email" />
    </div>
    <button class="btn sm" type="submit">Buscar</button>
  </form>

  {#if data.q}
    {#if data.results.length}
      <div class="table-wrap">
        <table class="tbl">
          <thead><tr><th>Socio</th><th>Membresía</th><th>Estado</th><th>Acciones</th></tr></thead>
          <tbody>
            {#each data.results as socio}
              {@const st = stateOf(socio)}
              <tr>
                <td>
                  <div class="person">
                    {#if socio.photo_path}
                      <img class="avatar sm" src={'/uploads/' + socio.photo_path} alt="" />
                    {:else}
                      <div class="avatar sm">{initials(socio)}</div>
                    {/if}
                    <div class="meta"><div class="name">{fullName(socio)}</div><div class="sub">DNI {socio.dni || '—'} · {socio.email}</div></div>
                  </div>
                </td>
                <td>{socio.membership?.membership?.plan_name || '—'}<div class="sub">{socio.membership?.membership ? 'Vence ' + socio.membership.membership.ends_on : 'Sin plan'}</div></td>
                <td>
                  <span class="badge {st.badge}">{st.label}</span>
                  {#if insideIds.has(socio.id)}<span class="badge info">Dentro</span>{/if}
                </td>
                <td>
                  <div class="actions">
                    {#if insideIds.has(socio.id)}
                      <form method="POST" action="?/exit">
                        <input type="hidden" name="userId" value={socio.id} />
                        <button class="btn sm" type="submit">Registrar salida</button>
                      </form>
                    {:else}
                      <form method="POST" action="?/enter">
                        <input type="hidden" name="userId" value={socio.id} />
                        <input type="hidden" name="method" value="manual" />
                        <button class="btn sm primary" type="submit">Ingreso manual</button>
                      </form>
                      {#if socio.facePhotos > 0}
                        <form method="POST" action="?/enter">
                          <input type="hidden" name="userId" value={socio.id} />
                          <input type="hidden" name="method" value="facial" />
                          <button class="btn sm" type="submit">Facial (demo)</button>
                        </form>
                      {/if}
                    {/if}
                  </div>
                </td>
              </tr>
            {/each}
          </tbody>
        </table>
      </div>
    {:else}
      <div class="empty"><div class="ico">🔍</div>Sin resultados para “{data.q}”.</div>
    {/if}
  {/if}

  <section class="section"><h2>Dentro del gimnasio</h2><span class="badge info">{data.inside.length}</span></section>
  {#if data.inside.length}
    <div class="table-wrap">
      <table class="tbl">
        <thead><tr><th>Socio</th><th>Ingreso</th><th>Permanencia</th><th>Método</th><th></th></tr></thead>
        <tbody>
          {#each data.inside as row}
            <tr>
              <td>
                <div class="person">
                  {#if row.photo_path}
                    <img class="avatar sm" src={'/uploads/' + row.photo_path} alt="" />
                  {:else}
                    <div class="avatar sm">{initials(row)}</div>
                  {/if}
                  <div class="meta"><div class="name">{fullName(row)}</div><div class="sub">{row.username}</div></div>
                </div>
              </td>
              <td>{dateTime(row.check_in_at)}</td>
              <td>{duration(row.check_in_at)}</td>
              <td class="muted">{row.method_in === 'facial' ? 'Facial' : 'Manual'}</td>
              <td>
                <form method="POST" action="?/exit">
                  <input type="hidden" name="userId" value={row.user_id} />
                  <button class="btn sm" type="submit">Salida</button>
                </form>
              </td>
            </tr>
          {/each}
        </tbody>
      </table>
    </div>
  {:else}
    <div class="empty"><div class="ico">🏋️</div>No hay nadie dentro ahora.</div>
  {/if}

  <section class="section"><h2>Últimos intentos</h2></section>
  <div class="table-wrap">
    <table class="tbl">
      <thead><tr><th>Hora</th><th>Socio</th><th>Método</th><th>Resultado</th></tr></thead>
      <tbody>
        {#each data.attempts as attempt}
          <tr>
            <td>{timeOnly(attempt.at)}</td>
            <td>{attempt.first_name ? fullName(attempt) : 'Desconocido'}</td>
            <td class="muted">{attempt.method === 'facial' ? 'Facial' : 'Manual'}</td>
            <td><span class="badge {attempt.result === 'allowed' ? 'ok' : attempt.result === 'denied' ? 'bad' : ''}">{attempt.result === 'allowed' ? 'Permitido' : attempt.result === 'denied' ? 'Denegado' : 'Desconocido'}</span>
              {#if attempt.message}<div class="sub">{attempt.message}</div>{/if}
            </td>
          </tr>
        {/each}
      </tbody>
    </table>
  </div>
  <p class="note" style="margin-top:10px">El botón “Facial (demo)” simula la identificación biométrica. La cámara y el matching real quedan pendientes de integración.</p>
</main>
