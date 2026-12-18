<script>
  import { goto } from '$app/navigation'
  import { publicGyms, register, login, homeForUser } from '../../lib/stores/auth.js'

  let gyms = $state([])
  let gymId = $state('')
  let firstName = $state('')
  let lastName = $state('')
  let dni = $state('')
  let birthDate = $state('')
  let phone = $state('')
  let email = $state('')
  let password = $state('')
  let consentAccepted = $state(false)
  let error = $state('')
  let loading = $state(true)
  let submitting = $state(false)

  async function loadGyms () {
    loading = true
    error = ''
    try {
      gyms = await publicGyms()
      if (gyms.length) gymId = String(gyms[0].id)
      if (!gyms.length) error = 'No hay sedes disponibles para registrarse.'
    } catch (err) {
      error = err?.message || 'No se pudieron cargar las sedes.'
    } finally {
      loading = false
    }
  }

  async function submit (event) {
    event.preventDefault()
    error = ''
    if (!gymId) { error = 'Elegí una sede.'; return }
    if (password.length < 8) { error = 'La contraseña debe tener al menos 8 caracteres.'; return }
    if (!consentAccepted) { error = 'Tenés que aceptar el consentimiento de datos.'; return }
    submitting = true
    try {
      await register({
        gymId: Number(gymId),
        email,
        password,
        firstName,
        lastName,
        dni,
        phone,
        birthDate: birthDate || null,
        consentAccepted: true,
      })
      const session = await login(email, password)
      const hasGym = session.gyms?.some(g => g.gymId === session.activeGymId)
      await goto(hasGym ? '/socio/perfil' : homeForUser(), { replaceState: true })
    } catch (err) {
      error = err?.message || 'No se pudo completar el registro.'
    } finally {
      submitting = false
    }
  }

  loadGyms()
</script>

<main class="auth-wrap">
  <div class="auth-card card">
    <div class="auth-brand">openGym</div>
    <h1>Crear cuenta de socio</h1>
    <p class="sub small">Completá tus datos. Quedarás pendiente de fotos hasta cargarlas en tu perfil.</p>

    {#if error}<div class="alert error" style="margin-top:12px">{error}</div>{/if}

    {#if loading}
      <div class="empty">Cargando sedes…</div>
    {:else}
      <form class="stack" style="margin-top:14px" onsubmit={submit}>
        <div class="field">
          <label for="gymId">Sede</label>
          <select id="gymId" class="input" bind:value={gymId} required>
            {#each gyms as gym}<option value={String(gym.id)}>{gym.name}</option>{/each}
          </select>
        </div>
        <div class="form-row">
          <div class="field"><label for="firstName">Nombre</label><input id="firstName" class="input" bind:value={firstName} required /></div>
          <div class="field"><label for="lastName">Apellido</label><input id="lastName" class="input" bind:value={lastName} required /></div>
        </div>
        <div class="form-row">
          <div class="field"><label for="dni">DNI</label><input id="dni" class="input" bind:value={dni} required /></div>
          <div class="field"><label for="birthDate">Nacimiento</label><input id="birthDate" class="input" type="date" bind:value={birthDate} /></div>
        </div>
        <div class="field"><label for="phone">Teléfono</label><input id="phone" class="input" type="tel" bind:value={phone} /></div>
        <div class="field"><label for="email">Email</label><input id="email" class="input" type="email" autocomplete="email" bind:value={email} required /></div>
        <div class="field">
          <label for="password">Contraseña (mín. 8)</label>
          <input id="password" class="input" type="password" autocomplete="new-password" bind:value={password} required />
        </div>
        <label class="row" style="gap:8px; align-items:flex-start">
          <input type="checkbox" bind:checked={consentAccepted} />
          <span class="small">Acepto el tratamiento de mis datos personales y de mis fotos faciales para la gestión del gimnasio. El reconocimiento facial biométrico no está habilitado en esta versión.</span>
        </label>
        <button class="btn primary" type="submit" disabled={submitting}>
          {submitting ? 'Creando cuenta…' : 'Registrarme'}
        </button>
      </form>
    {/if}

    <p class="small dim auth-alt">¿Ya tenés cuenta? <a class="link" href="/login">Ingresar</a></p>
  </div>
</main>
