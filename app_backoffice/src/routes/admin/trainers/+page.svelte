<script>
  import { fullName, dateTime, USER_STATUS } from '../../../lib/gym.js'

  let { data, form } = $props()
</script>

<main class="page wide">
  <header class="hdr">
    <div>
      <h1>Trainers</h1>
      <div class="sub">Cuentas de entrenadores y asignación de socios.</div>
    </div>
  </header>

  {#if form?.message}<div class="alert ok">{form.message}</div>{/if}
  {#if form?.error}<div class="alert error">{form.error}</div>{/if}

  <section class="card">
    <h2>Crear trainer</h2>
    <form method="POST" action="?/create" class="stack" style="margin-top:12px">
      <div class="form-row">
        <div class="field"><label for="first_name">Nombre</label><input id="first_name" class="input" name="first_name" /></div>
        <div class="field"><label for="last_name">Apellido</label><input id="last_name" class="input" name="last_name" /></div>
      </div>
      <div class="form-row">
        <div class="field"><label for="email">Email</label><input id="email" class="input" name="email" type="email" required /></div>
        <div class="field"><label for="password">Contraseña</label><input id="password" class="input" name="password" type="text" required minlength="8" /></div>
      </div>
      <div class="form-row">
        <div class="field"><label for="dni">DNI</label><input id="dni" class="input" name="dni" /></div>
        <div class="field"><label for="phone">Teléfono</label><input id="phone" class="input" name="phone" /></div>
      </div>
      <button class="btn primary" type="submit" style="max-width:240px">Crear trainer</button>
    </form>
  </section>

  <section class="card" style="margin-top:12px">
    <h2>Asignar trainer a socio</h2>
    {#if data.trainers.length && data.socios.length}
      <form method="POST" action="?/assign" class="stack" style="margin-top:12px">
        <div class="form-row">
          <div class="field">
            <label for="trainerUserId">Trainer</label>
            <select id="trainerUserId" class="input" name="trainerUserId" required>
              <option value="">Elegí un trainer</option>
              {#each data.trainers as trainer}
                <option value={trainer.id}>{fullName(trainer)} ({trainer.email || 'sin email'})</option>
              {/each}
            </select>
          </div>
          <div class="field">
            <label for="socioUserId">Socio</label>
            <select id="socioUserId" class="input" name="socioUserId" required>
              <option value="">Elegí un socio</option>
              {#each data.socios as socio}
                <option value={socio.id}>{fullName(socio)} ({socio.dni || socio.email || 'sin DNI'})</option>
              {/each}
            </select>
          </div>
        </div>
        <button class="btn primary" type="submit" style="max-width:240px">Asignar</button>
      </form>
    {:else}
      <p class="note" style="margin-top:8px">Necesitás al menos un trainer y un socio para crear asignaciones.</p>
    {/if}
  </section>

  <section class="section"><h2>Trainers existentes</h2></section>
  <div class="table-wrap">
    <table class="tbl">
      <thead><tr><th>Trainer</th><th>DNI</th><th>Alta</th><th>Estado</th></tr></thead>
      <tbody>
        {#each data.trainers as trainer}
          {@const status = USER_STATUS[trainer.active ? trainer.status : 'inactive'] || USER_STATUS.active}
          <tr>
            <td><div class="name">{fullName(trainer)}</div><div class="sub">{trainer.email || '—'}</div></td>
            <td class="muted">{trainer.dni || '—'}</td>
            <td class="muted">{dateTime(trainer.created_at)}</td>
            <td><span class="badge {status.badge}">{status.label}</span></td>
          </tr>
        {:else}
          <tr><td colspan="4" class="muted">Sin trainers registrados.</td></tr>
        {/each}
      </tbody>
    </table>
  </div>

  <section class="section"><h2>Asignaciones</h2></section>
  <div class="table-wrap">
    <table class="tbl">
      <thead><tr><th>Trainer</th><th>Socio</th><th>Desde</th><th>Estado</th><th></th></tr></thead>
      <tbody>
        {#each data.assignments as assignment}
          <tr>
            <td>{assignment.trainer_name}</td>
            <td>{assignment.socio_name}</td>
            <td class="muted">{dateTime(assignment.since)}</td>
            <td><span class="badge {assignment.active ? 'ok' : 'bad'}">{assignment.active ? 'Activa' : 'Inactiva'}</span></td>
            <td>
              <form method="POST" action="?/toggle">
                <input type="hidden" name="trainerUserId" value={assignment.trainer_user_id} />
                <input type="hidden" name="socioUserId" value={assignment.socio_user_id} />
                <input type="hidden" name="active" value={assignment.active ? '0' : '1'} />
                <button class="btn sm {assignment.active ? 'danger' : ''}" type="submit">
                  {assignment.active ? 'Desasignar' : 'Reasignar'}
                </button>
              </form>
            </td>
          </tr>
        {:else}
          <tr><td colspan="5" class="muted">Sin asignaciones todavía.</td></tr>
        {/each}
      </tbody>
    </table>
  </div>
</main>
