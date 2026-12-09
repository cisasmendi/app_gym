<script>
  import { fullName, dateTime, USER_STATUS } from '../../../lib/gym.js'

  let { data, form } = $props()
</script>

<main class="page wide">
  <header class="hdr">
    <div>
      <h1>Managers</h1>
      <div class="sub">Cuentas de recepción y control de acceso.</div>
    </div>
  </header>

  {#if form?.message}<div class="alert ok">{form.message}</div>{/if}
  {#if form?.error}<div class="alert error">{form.error}</div>{/if}

  <section class="card">
    <h2>Crear manager</h2>
    <p class="sub" style="margin-top:4px">La invitación por email queda pendiente; por ahora la contraseña se define acá.</p>
    <form method="POST" action="?/create" class="stack" style="margin-top:12px">
      <div class="form-row">
        <div class="field"><label for="first_name">Nombre</label><input id="first_name" class="input" name="first_name" /></div>
        <div class="field"><label for="last_name">Apellido</label><input id="last_name" class="input" name="last_name" /></div>
      </div>
      <div class="form-row">
        <div class="field"><label for="username">Usuario</label><input id="username" class="input" name="username" required /></div>
        <div class="field"><label for="email">Email</label><input id="email" class="input" name="email" type="email" required /></div>
      </div>
      <div class="form-row">
        <div class="field"><label for="dni">DNI</label><input id="dni" class="input" name="dni" /></div>
        <div class="field"><label for="password">Contraseña</label><input id="password" class="input" name="password" type="text" required minlength="8" /></div>
      </div>
      <button class="btn primary" type="submit" style="max-width:240px">Crear manager</button>
    </form>
  </section>

  <section class="section"><h2>Managers existentes</h2></section>
  <div class="table-wrap">
    <table class="tbl">
      <thead><tr><th>Manager</th><th>Usuario</th><th>Alta</th><th>Estado</th><th></th></tr></thead>
      <tbody>
        {#each data.managers as manager}
          {@const status = USER_STATUS[manager.active ? manager.status : 'inactive'] || USER_STATUS.active}
          <tr>
            <td><div class="name">{fullName(manager)}</div><div class="sub">{manager.email || '—'}</div></td>
            <td class="muted">{manager.username}</td>
            <td class="muted">{dateTime(manager.created_at)}</td>
            <td><span class="badge {status.badge}">{status.label}</span></td>
            <td>
              <form method="POST" action="?/toggle">
                <input type="hidden" name="userId" value={manager.id} />
                <input type="hidden" name="active" value={manager.active ? '0' : '1'} />
                <button class="btn sm {manager.active ? 'danger' : ''}" type="submit">{manager.active ? 'Desactivar' : 'Activar'}</button>
              </form>
            </td>
          </tr>
        {/each}
      </tbody>
    </table>
  </div>
</main>
