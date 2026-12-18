<script>
  import { goto } from '$app/navigation'
  import { resetPassword } from '../../lib/stores/auth.js'

  let token = $state('')
  let password = $state('')
  let confirmPassword = $state('')
  let error = $state('')
  let message = $state('')
  let submitting = $state(false)

  function readToken () {
    if (typeof location === 'undefined') return
    token = new URLSearchParams(location.search).get('token') || ''
  }

  async function submit (event) {
    event.preventDefault()
    error = ''
    message = ''
    if (!token) { error = 'Falta el token de recuperación.'; return }
    if (password.length < 8) { error = 'La contraseña debe tener al menos 8 caracteres.'; return }
    if (password !== confirmPassword) { error = 'Las contraseñas no coinciden.'; return }
    submitting = true
    try {
      await resetPassword(token, password)
      message = 'Contraseña actualizada. Ya podés iniciar sesión.'
      setTimeout(() => goto('/login', { replaceState: true }), 900)
    } catch (err) {
      error = err?.message || 'No se pudo cambiar la contraseña.'
    } finally {
      submitting = false
    }
  }

  readToken()
</script>

<main class="auth-wrap">
  <div class="auth-card card">
    <div class="auth-brand">openGym</div>
    <h1>Nueva contraseña</h1>
    <p class="sub small">Definí la contraseña nueva para tu cuenta.</p>

    {#if message}<div class="alert ok" style="margin-top:12px">{message}</div>{/if}
    {#if error}<div class="alert error" style="margin-top:12px">{error}</div>{/if}

    <form class="stack" style="margin-top:14px" onsubmit={submit}>
      <div class="field">
        <label for="token">Token</label>
        <input id="token" class="input" bind:value={token} required />
      </div>
      <div class="field">
        <label for="password">Contraseña nueva (mín. 8)</label>
        <input id="password" class="input" type="password" autocomplete="new-password" bind:value={password} required />
      </div>
      <div class="field">
        <label for="confirmPassword">Repetir contraseña</label>
        <input id="confirmPassword" class="input" type="password" autocomplete="new-password" bind:value={confirmPassword} required />
      </div>
      <button class="btn primary" type="submit" disabled={submitting}>
        {submitting ? 'Guardando…' : 'Guardar contraseña'}
      </button>
    </form>

    <p class="small dim auth-alt"><a class="link" href="/login">Volver al login</a></p>
  </div>
</main>
