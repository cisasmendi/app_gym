<script>
  let { form } = $props()
</script>

<main class="auth-wrap">
  <div class="auth-card card">
    <div class="auth-brand">🏋️ <span>openGym</span></div>
    <h1>Registro de socio</h1>
    <p class="dim small">Creá tu cuenta. Después vas a poder cargar tus fotos para el ingreso facial.</p>

    {#if form?.error}<div class="alert error">{form.error}</div>{/if}

    <form method="POST" class="stack">
      <div class="form-row">
        <div class="field">
          <label for="first_name">Nombre</label>
          <input id="first_name" class="input" name="first_name" value={form?.first_name || ''} required />
        </div>
        <div class="field">
          <label for="last_name">Apellido</label>
          <input id="last_name" class="input" name="last_name" value={form?.last_name || ''} required />
        </div>
      </div>
      <div class="form-row">
        <div class="field">
          <label for="dni">DNI</label>
          <input id="dni" class="input" name="dni" inputmode="numeric" value={form?.dni || ''} required />
        </div>
        <div class="field">
          <label for="birth_date">Fecha de nacimiento</label>
          <input id="birth_date" class="input" name="birth_date" type="date" value={form?.birth_date || ''} />
        </div>
      </div>
      <div class="form-row">
        <div class="field">
          <label for="phone">Teléfono</label>
          <input id="phone" class="input" name="phone" value={form?.phone || ''} />
        </div>
        <div class="field">
          <label for="email">Email</label>
          <input id="email" class="input" name="email" type="email" value={form?.email || ''} required />
        </div>
      </div>
      <div class="form-row">
        <div class="field">
          <label for="password">Contraseña</label>
          <input id="password" class="input" name="password" type="password" autocomplete="new-password" required />
        </div>
        <div class="field">
          <label for="confirm">Repetir contraseña</label>
          <input id="confirm" class="input" name="confirm" type="password" autocomplete="new-password" required />
        </div>
      </div>

      <label class="check">
        <input type="checkbox" name="consent" checked={!!form?.consent} />
        <span>
          Acepto el tratamiento de mis datos personales y biométricos para el control de acceso.
          Puedo retirar el consentimiento desde mi perfil.
        </span>
      </label>

      <button class="btn primary" type="submit">Crear cuenta</button>
    </form>

    <p class="small dim auth-alt">¿Ya tenés cuenta? <a href="/login">Ingresá</a></p>
  </div>
</main>
