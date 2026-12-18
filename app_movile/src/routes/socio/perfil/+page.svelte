<script>
  import { onMount } from 'svelte'
  import { goto } from '$app/navigation'
  import { auth, updateLocalUser, logout } from '../../../lib/stores/auth.js'
  import { apiGet, apiFetch, apiPatch, apiPut, apiPost, apiDelete, getMediaBlobUrl } from '../../../lib/api/client.js'
  import { pickImage, pickImages } from '../../../lib/native/camera.js'
  import { dateOnly, initials, fullName, USER_STATUS } from '../../../lib/gym.js'

  let loading = $state(true)
  let error = $state('')
  let notice = $state('')

  let profile = $state(null)
  let photos = $state({ items: [], faceCount: 0, maxFacePhotos: 5, profilePhotoId: null })
  let avatarUrl = $state(null)
  let facePhotos = $state([])

  let firstName = $state('')
  let lastName = $state('')
  let phone = $state('')
  let email = $state('')

  let medicalConditions = $state('')
  let medications = $state('')
  let allergies = $state('')
  let medicalNotes = $state('')
  let medicalUpdatedAt = $state(null)

  let savingProfile = $state(false)
  let savingMedical = $state(false)
  let uploading = $state(false)
  let withdrawing = $state(false)
  let deletingId = $state(null)
  let deletingAccount = $state(false)
  let consentChecked = $state(false)

  const status = $derived(USER_STATUS[profile?.status] || USER_STATUS.active)
  const faceItems = $derived((photos?.items || []).filter(item => item.kind === 'face'))
  const canAddFace = $derived((photos?.faceCount || 0) < (photos?.maxFacePhotos || 5))

  function applyProfile (data) {
    profile = data
    firstName = data?.firstName || ''
    lastName = data?.lastName || ''
    phone = data?.phone || ''
    email = data?.email || ''
    medicalConditions = data?.medicalConditions || ''
    medications = data?.medications || ''
    allergies = data?.allergies || ''
    medicalNotes = data?.medicalNotes || ''
    medicalUpdatedAt = data?.medicalUpdatedAt || null
    consentChecked = Boolean(data?.consentAt)
  }

  async function loadPhotos (gymId) {
    const res = await apiGet(`/gyms/${gymId}/me/photos`)
    photos = {
      items: res?.items || [],
      faceCount: res?.faceCount || 0,
      maxFacePhotos: res?.maxFacePhotos || 5,
      profilePhotoId: res?.profilePhotoId ?? null,
    }
    if (photos.profilePhotoId) {
      avatarUrl = await getMediaBlobUrl(gymId, photos.profilePhotoId).catch(() => null)
    } else {
      avatarUrl = null
    }
    const faces = photos.items.filter(item => item.kind === 'face')
    const loaded = await Promise.all(faces.map(async item => ({
      ...item,
      url: await getMediaBlobUrl(gymId, item.id).catch(() => null),
    })))
    facePhotos = loaded
  }

  async function load () {
    const gymId = $auth.activeGymId
    if (!gymId) return
    loading = true
    error = ''
    try {
      const [me, med] = await Promise.all([
        apiGet(`/gyms/${gymId}/me`),
        apiGet(`/gyms/${gymId}/me/medical`),
      ])
      applyProfile({ ...me, ...med })
      await loadPhotos(gymId)
    } catch (err) {
      error = err?.message || 'No se pudo cargar tu perfil.'
    } finally {
      loading = false
    }
  }

  async function saveProfile (event) {
    event.preventDefault()
    const gymId = $auth.activeGymId
    if (!gymId) return
    savingProfile = true
    error = ''
    notice = ''
    try {
      const updated = await apiPatch(`/gyms/${gymId}/me`, {
        firstName, lastName, phone, email,
      })
      applyProfile({ ...updated, medicalConditions, medications, allergies, medicalNotes, medicalUpdatedAt })
      updateLocalUser({
        firstName: updated.firstName || '',
        lastName: updated.lastName || '',
        email: updated.email || '',
      })
      notice = 'Datos personales guardados.'
    } catch (err) {
      error = err?.message || 'No se pudieron guardar los datos personales.'
    } finally {
      savingProfile = false
    }
  }

  async function saveMedical (event) {
    event.preventDefault()
    const gymId = $auth.activeGymId
    if (!gymId) return
    savingMedical = true
    error = ''
    notice = ''
    try {
      const saved = await apiPut(`/gyms/${gymId}/me/medical`, {
        medicalConditions, medications, allergies, medicalNotes,
      })
      medicalConditions = saved?.medicalConditions || ''
      medications = saved?.medications || ''
      allergies = saved?.allergies || ''
      medicalNotes = saved?.medicalNotes || ''
      medicalUpdatedAt = saved?.medicalUpdatedAt || null
      notice = 'Historia clínica guardada.'
    } catch (err) {
      error = err?.message || 'No se pudo guardar la historia clínica.'
    } finally {
      savingMedical = false
    }
  }

  async function uploadPhoto (kind, source) {
    const gymId = $auth.activeGymId
    if (!gymId || uploading) return
    error = ''
    notice = ''
    if (kind === 'face' && !consentChecked) {
      error = 'Aceptá el consentimiento de datos biométricos antes de cargar fotos faciales.'
      return
    }
    try {
      let files = []
      if (kind === 'face') {
        const remaining = Math.max(1, (photos.maxFacePhotos || 5) - (photos.faceCount || 0))
        if (source === 'camera') {
          const file = await pickImage({ source: 'camera', prefix: 'rostro' })
          files = file ? [file] : []
        } else {
          files = await pickImages({ limit: remaining, prefix: 'rostro' })
          if (files.length > remaining) files = files.slice(0, remaining)
        }
      } else {
        const file = await pickImage({ source, prefix: 'perfil' })
        files = file ? [file] : []
      }
      if (!files.length) return
      uploading = true
      for (const file of files) {
        const form = new FormData()
        form.append('file', file)
        await apiFetch(`/gyms/${gymId}/me/photos?kind=${kind}`, { method: 'POST', body: form })
      }
      await loadPhotos(gymId)
      notice = kind === 'profile' ? 'Foto de perfil actualizada.' : 'Fotos faciales cargadas.'
    } catch (err) {
      if (!/cancel/i.test(err?.message || '')) {
        error = err?.message || 'No se pudo subir la foto.'
      }
    } finally {
      uploading = false
    }
  }

  async function deleteFace (id) {
    const gymId = $auth.activeGymId
    if (!gymId || deletingId) return
    if (!confirm('¿Borrar esta foto facial?')) return
    deletingId = id
    error = ''
    notice = ''
    try {
      await apiDelete(`/gyms/${gymId}/me/photos/${id}`)
      await loadPhotos(gymId)
      notice = 'Foto facial eliminada.'
    } catch (err) {
      error = err?.message || 'No se pudo borrar la foto.'
    } finally {
      deletingId = null
    }
  }

  async function withdrawConsent () {
    const gymId = $auth.activeGymId
    if (!gymId || withdrawing) return
    if (!confirm('¿Retirar el consentimiento y borrar todas tus fotos faciales? Esta acción no se puede deshacer.')) return
    withdrawing = true
    error = ''
    notice = ''
    try {
      const res = await apiPost(`/gyms/${gymId}/me/consent/withdraw`, {})
      profile = { ...profile, consentAt: null, status: res?.status || 'pending_photos' }
      await loadPhotos(gymId)
      notice = `Consentimiento retirado. Se borraron ${res?.removed ?? 0} foto(s) facial(es).`
    } catch (err) {
      error = err?.message || 'No se pudo retirar el consentimiento.'
    } finally {
      withdrawing = false
    }
  }

  async function deleteAccount () {
    const gymId = $auth.activeGymId
    if (!gymId || deletingAccount) return
    if (!confirm('¿Eliminar tu cuenta y todos tus datos? Se borrarán tus fotos y datos personales; los registros contables quedan anonimizados. Esta acción no se puede deshacer.')) return
    deletingAccount = true
    error = ''
    notice = ''
    try {
      await apiDelete(`/gyms/${gymId}/me`)
      await logout()
      await goto('/login', { replaceState: true })
    } catch (err) {
      error = err?.message || 'No se pudo eliminar la cuenta.'
    } finally {
      deletingAccount = false
    }
  }

  onMount(() => {
    load()
  })
</script>

<main class="page">
  <header class="hdr">
    <div>
      <h1>Perfil y fotos</h1>
      <div class="sub">Datos personales, foto de perfil, fotos faciales e historia clínica.</div>
    </div>
  </header>

  {#if notice}<div class="alert ok">{notice}</div>{/if}
  {#if error}<div class="alert error">{error}</div>{/if}

  {#if loading}
    <div class="empty">Cargando tu perfil…</div>
  {:else if profile}
    {#if !medicalUpdatedAt}
      <div class="alert warn">
        Completá tu historia clínica (enfermedades y medicación).
        <a class="link" href="#historia-clinica">Completar ahora</a>
      </div>
    {/if}

    <section class="card">
      <div class="person">
        {#if avatarUrl}
          <img class="avatar lg" src={avatarUrl} alt="Foto de perfil" />
        {:else}
          <div class="avatar lg">{initials(profile)}</div>
        {/if}
        <div class="meta" style="flex:1">
          <h2>{fullName(profile)}</h2>
          <div class="sub">{profile.email}</div>
          <div class="tag-row" style="margin-top:8px">
            <span class="badge {status.badge}">{status.label}</span>
            <span class="badge">{photos.faceCount} foto(s) facial(es)</span>
            <span class="badge {profile.consentAt ? 'ok' : 'warn'}">
              {profile.consentAt ? 'Consentimiento vigente' : 'Sin consentimiento'}
            </span>
          </div>
        </div>
      </div>
      <div class="actions" style="margin-top:12px">
        <button class="btn sm" type="button" disabled={uploading}
                onclick={() => uploadPhoto('profile', 'photos')}>Elegir foto de perfil</button>
        <button class="btn sm" type="button" disabled={uploading}
                onclick={() => uploadPhoto('profile', 'camera')}>Tomar foto de perfil</button>
      </div>
    </section>

    <section class="card">
      <h2>Fotos faciales y consentimiento</h2>
      <p class="sub" style="margin-top:6px">
        Cargá entre 3 y 5 fotos de tu rostro, de frente y con buena luz. En esta versión el ingreso
        al gimnasio es manual (sin reconocimiento biométrico automático).
      </p>
      <div class="alert" style="margin-top:12px">
        <strong>Consentimiento (versión {profile.consentVersion || 'v1'}):</strong>
        al aceptar, guardamos tus fotos faciales (hasta 5), cifradas en el servidor de la sede y
        asociadas a tu cuenta y DNI, para identificación del socio y control de acceso cuando el
        gimnasio lo habilite. Se conservan mientras tu cuenta esté activa o hasta que retires el
        consentimiento. Podés retirarlo cuando quieras y se borran todas tus fotos faciales.
      </div>
      {#if !profile.consentAt}
        <label class="row" style="gap:8px; align-items:flex-start; margin-top:12px">
          <input type="checkbox" bind:checked={consentChecked} />
          <span class="small">Acepto el tratamiento de mis datos biométricos (versión {profile.consentVersion || 'v1'}).</span>
        </label>
      {:else}
        <p class="note" style="margin-top:8px">Consentimiento vigente desde {dateOnly(profile.consentAt)} · versión {profile.consentVersion || 'v1'}.</p>
      {/if}

      {#if facePhotos.length}
        <div class="photo-grid" style="margin-top:12px">
          {#each facePhotos as photo (photo.id)}
            <div style="display:flex;flex-direction:column;gap:6px">
              {#if photo.url}
                <img src={photo.url} alt="Foto facial" />
              {:else}
                <div class="photo-placeholder">Sin vista</div>
              {/if}
              <button class="btn danger sm" type="button" disabled={deletingId === photo.id}
                      onclick={() => deleteFace(photo.id)}>
                {deletingId === photo.id ? 'Borrando…' : 'Borrar'}
              </button>
            </div>
          {/each}
        </div>
      {:else}
        <div class="empty" style="padding:22px 10px"><div class="ico">📷</div>Todavía no cargaste fotos faciales.</div>
      {/if}

      {#if canAddFace}
        <div class="actions" style="margin-top:14px">
          <button class="btn primary sm" type="button" disabled={uploading || !consentChecked}
                  onclick={() => uploadPhoto('face', 'camera')}>Tomar foto facial</button>
          <button class="btn sm" type="button" disabled={uploading || !consentChecked}
                  onclick={() => uploadPhoto('face', 'photos')}>Elegir fotos faciales</button>
        </div>
      {:else}
        <p class="note" style="margin-top:12px">Ya tenés el máximo de {photos.maxFacePhotos} fotos faciales.</p>
      {/if}
      {#if uploading}<p class="note" style="margin-top:8px">Subiendo foto…</p>{/if}

      {#if (photos.faceCount || 0) > 0}
        <div class="actions" style="margin-top:14px">
          <button class="btn danger sm" type="button" disabled={withdrawing}
                  onclick={withdrawConsent}>
            {withdrawing ? 'Retirando…' : 'Retirar consentimiento y borrar fotos faciales'}
          </button>
        </div>
      {/if}
    </section>

    <section class="card">
      <h2>Datos personales</h2>
      <form class="stack" style="margin-top:12px" onsubmit={saveProfile}>
        <div class="form-row">
          <div class="field">
            <label for="firstName">Nombre</label>
            <input id="firstName" class="input" bind:value={firstName} />
          </div>
          <div class="field">
            <label for="lastName">Apellido</label>
            <input id="lastName" class="input" bind:value={lastName} />
          </div>
        </div>
        <div class="form-row">
          <div class="field">
            <label for="phone">Teléfono</label>
            <input id="phone" class="input" bind:value={phone} />
          </div>
          <div class="field">
            <label for="email">Email</label>
            <input id="email" class="input" type="email" bind:value={email} />
          </div>
        </div>
        <div class="kv" style="margin-top:4px">
          <dt>DNI</dt><dd>{profile.dni || '—'}</dd>
          <dt>Nacimiento</dt><dd>{profile.birthDate ? dateOnly(profile.birthDate) : '—'}</dd>
          <dt>Alta</dt><dd>{dateOnly(profile.createdAt)}</dd>
        </div>
        <button class="btn" type="submit" disabled={savingProfile}>
          {savingProfile ? 'Guardando…' : 'Guardar cambios'}
        </button>
      </form>
    </section>

    <section class="card" id="historia-clinica">
      <div class="row between">
        <h2>Historia clínica</h2>
        {#if medicalUpdatedAt}
          <span class="badge ok">Actualizada {dateOnly(medicalUpdatedAt)}</span>
        {:else}
          <span class="badge warn">Pendiente</span>
        {/if}
      </div>
      <p class="sub" style="margin-top:6px">
        Información útil para el personal ante una emergencia o para adaptar tu entrenamiento.
        Completala aunque no tengas ninguna condición.
      </p>
      <form class="stack" style="margin-top:14px" onsubmit={saveMedical}>
        <div class="field">
          <label for="medicalConditions">¿Padecés alguna enfermedad o condición?</label>
          <textarea id="medicalConditions" class="input" rows="3"
            placeholder="Ej.: hipertensión, diabetes, asma, epilepsia, problemas cardíacos..."
            bind:value={medicalConditions}></textarea>
        </div>
        <div class="field">
          <label for="medications">Medicación actual</label>
          <textarea id="medications" class="input" rows="2"
            placeholder="Ej.: enalapril 10 mg, salbutamol a demanda..."
            bind:value={medications}></textarea>
        </div>
        <div class="form-row">
          <div class="field">
            <label for="allergies">Alergias</label>
            <textarea id="allergies" class="input" rows="2"
              placeholder="Ej.: penicilina, látex..." bind:value={allergies}></textarea>
          </div>
          <div class="field">
            <label for="medicalNotes">Observaciones / lesiones</label>
            <textarea id="medicalNotes" class="input" rows="2"
              placeholder="Ej.: lesión de rodilla derecha..." bind:value={medicalNotes}></textarea>
          </div>
        </div>
        <button class="btn primary" type="submit" style="max-width:280px" disabled={savingMedical}>
          {savingMedical ? 'Guardando…' : 'Guardar historia clínica'}
        </button>
      </form>
      <p class="note" style="margin-top:10px">
        Dato sensible: no se muestra en los listados del personal. Solo lo ve el socio desde la app.
      </p>
    </section>

    <section class="card">
      <h2>Eliminar cuenta</h2>
      <p class="sub" style="margin-top:6px">
        Borra tus fotos faciales y de perfil, anonimiza tus datos personales y cierra tu sesión.
        Los registros contables y asistencias se conservan anonimizados.
      </p>
      <button class="btn danger sm" type="button" style="margin-top:12px"
              disabled={deletingAccount} onclick={deleteAccount}>
        {deletingAccount ? 'Eliminando…' : 'Eliminar mi cuenta y datos'}
      </button>
    </section>

    <p class="note">
      Retirar el consentimiento elimina las fotos faciales y deshabilita el acceso facial hasta volver a cargarlas.
    </p>
  {/if}
</main>
