<script>
  import { goto } from '$app/navigation'
  import { forgotPassword } from '../../lib/stores/auth.js'

  let email = $state('')
  let message = $state('')
  let resetToken = $state('')
  let error = $state('')
  let submitting = $state(false)

  async function submit (event) {
    event.preventDefault()
    error = ''
    message = ''
    resetToken = ''
    submitting = true
    try {
      const res = await forgotPassword(email)
      message = res?.message || 'Si el email existe, vas a recibir las instrucciones para recuperar tu cuenta.'
      if (res?.resetToken) resetToken = res.resetToken
    } catch (err) {
      error = err?.message || 'No se pudo solicitar la recuperación.'
    } finally {
      submitting = false
    }
  }
</script>

<main class="auth-wrap">
  <div class="auth-card card">
    <div class="auth-brand">openGym</div>
    <h1>Recuperar contraseña</h1>
    <p class="sub small">Ingresá tu email y te enviamos el enlace para definir una nueva contraseña.</p>

    {#if message}<div class="alert ok" style="margin-top:12px">{message}</div>{/if}
    {#if error}<div class="alert error" style="margin-top:12px">{error}</div>{/if}

    <form class="stack" style="margin-top:14px" onsubmit={submit}>
      <div class="field">
        <label for="email">Email</label>
        <input id="email" class="input" type="email" autocomplete="email" bind:value={email} required />
      </div>
      <button class="btn primary" type="submit" disabled={submitting}>
        {submitting ? 'Enviando…' : 'Enviar instrucciones'}
      </button>
    </form>

    {#if resetToken}
      <div class="alert warn" style="margin-top:12px">
        Modo desarrollo: no hay envío de email configurado.
        <a class="link" href={`/reset-password?token=${encodeURIComponent(resetToken)}`}>Definir nueva contraseña</a>
      </div>
    {/if}

    <p class="small dim auth-alt"><a class="link" href="/login">Volver al login</a></p>
  </div>
</main>
