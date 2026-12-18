<script>
  import { goto } from '$app/navigation'
  import { auth, login, homeForUser } from '../../lib/stores/auth.js'

  let identifier = $state('')
  let password = $state('')
  let error = $state('')
  let submitting = $state(false)

  async function submit (event) {
    event.preventDefault()
    error = ''
    if (!identifier.trim() || !password) {
      error = 'Completá email y contraseña.'
      return
    }
    submitting = true
    try {
      const session = await login(identifier, password)
      const hasGym = session.gyms?.some(g => g.gymId === session.activeGymId)
      await goto(hasGym ? homeForUser() : '/login', { replaceState: true })
    } catch (err) {
      error = err?.message || $auth.error || 'No se pudo iniciar sesión.'
    } finally {
      submitting = false
    }
  }
</script>

<main class="auth-wrap">
  <div class="auth-card card">
    <div class="auth-brand">openGym</div>
    <h1>Ingresar</h1>
    <p class="sub small">Portal del socio y panel del trainer.</p>

    {#if error}<div class="alert error" style="margin-top:12px">{error}</div>{/if}
    {#if $auth.error && !error}<div class="alert error" style="margin-top:12px">{$auth.error}</div>{/if}

    <form class="stack" style="margin-top:14px" onsubmit={submit}>
      <div class="field">
        <label for="identifier">Email o usuario</label>
        <input id="identifier" class="input" name="identifier" autocomplete="username"
               bind:value={identifier} required />
      </div>
      <div class="field">
        <label for="password">Contraseña</label>
        <input id="password" class="input" name="password" type="password"
               autocomplete="current-password" bind:value={password} required />
      </div>
      <button class="btn primary" type="submit" disabled={submitting}>
        {submitting ? 'Ingresando…' : 'Ingresar'}
      </button>
    </form>

    <p class="small dim auth-alt">
      ¿No tenés cuenta? <a class="link" href="/register">Registrate</a> · <a class="link" href="/forgot-password">Olvidé mi contraseña</a>
    </p>

    <p class="small dim auth-alt">
      Las cuentas también las crea el gimnasio desde el backoffice. ¿No tenés acceso? Consultá en recepción.
    </p>

    <div class="demo-box">
      <div class="small dim">Usuarios de prueba (sede demo)</div>
      <div class="demo-grid">
        <span>socio@demo.gym</span><code>Demo1234!</code>
        <span>trainer@demo.gym</span><code>Demo1234!</code>
        <span>admin@demo.gym</span><code>Demo1234!</code>
      </div>
    </div>
  </div>
</main>
