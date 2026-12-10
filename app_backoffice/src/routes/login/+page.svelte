<script>
  let { form } = $props()
</script>

<main class="auth-wrap">
  <div class="auth-card card">
    <div class="auth-brand">🏋️ <span>openGym</span></div>
    <h1>Ingresar</h1>
    <p class="dim small">Panel de socios, managers y administración.</p>

    {#if form?.error}<div class="alert error">{form.error}</div>{/if}

    <form method="POST" class="stack">
      <div class="field">
        <label for="username">Usuario o email</label>
        <input id="username" class="input" name="username" autocomplete="username" value={form?.username || ''} required />
      </div>
      <div class="field">
        <label for="password">Contraseña</label>
        <input id="password" class="input" name="password" type="password" autocomplete="current-password" required />
      </div>
      <button class="btn primary" type="submit">Ingresar</button>
    </form>

    <p class="small dim auth-alt">¿Sos nuevo? <a href="/registro">Registrate como socio</a></p>

    <div class="demo-box">
      <div class="small dim">Usuarios de prueba</div>
      <div class="demo-grid">
        <span>admin</span><code>admin123</code>
        <span>manager</span><code>manager123</code>
        <span>usuario</span><code>usuario123</code>
      </div>
    </div>
  </div>
</main>
