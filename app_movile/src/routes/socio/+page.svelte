<script>
  import { onMount } from 'svelte'
  import { auth } from '../../lib/stores/auth.js'
  import { apiGet, getMediaBlobUrl } from '../../lib/api/client.js'
  import {
    money, dateOnly, dateTime, duration, MEMBER_STATE, METHOD_LABEL, PAYMENT_STATUS, initials,
  } from '../../lib/gym.js'

  let loading = $state(true)
  let error = $state('')
  let data = $state(null)
  let avatarUrl = $state(null)

  const profile = $derived(data?.profile)
  const member = $derived(data?.member)
  const membership = $derived(member?.membership || null)
  const state = $derived(MEMBER_STATE[member?.state] || MEMBER_STATE.none)
  const needPhotos = $derived((data?.photos?.faceCount || 0) === 0 || profile?.status === 'pending_photos')
  const medicalComplete = $derived(!!profile?.medicalUpdatedAt)

  function displayName () {
    return [profile?.firstName, profile?.lastName].filter(Boolean).join(' ') || profile?.email || $auth.user?.email || ''
  }

  async function load () {
    const gymId = $auth.activeGymId
    const userId = $auth.user?.userId
    if (!gymId || !userId) return
    loading = true
    error = ''
    try {
      const [profileRes, memberRes, paymentsRes, visitsRes, photosRes, progressRes] = await Promise.all([
        apiGet(`/gyms/${gymId}/me`),
        apiGet(`/gyms/${gymId}/members/${userId}`),
        apiGet(`/gyms/${gymId}/payments?userId=${userId}&limit=5`),
        apiGet(`/gyms/${gymId}/attendance/members/${userId}?limit=5`),
        apiGet(`/gyms/${gymId}/me/photos`),
        apiGet(`/gyms/${gymId}/socios/${userId}/progress`).catch(() => null),
      ])
      data = {
        profile: profileRes,
        member: memberRes,
        payments: paymentsRes?.items || [],
        visits: visitsRes?.items || [],
        photos: photosRes,
        progress: progressRes,
      }
      if (photosRes?.profilePhotoId) {
        avatarUrl = await getMediaBlobUrl(gymId, photosRes.profilePhotoId).catch(() => null)
      } else {
        avatarUrl = null
      }
    } catch (err) {
      error = err?.message || 'No se pudieron cargar tus datos.'
    } finally {
      loading = false
    }
  }

  onMount(() => {
    load()
  })
</script>

<main class="page">
  <header class="hdr">
    <div>
      <h1>Hola{profile ? `, ${profile.firstName || $auth.user?.firstName || ''}` : ''}</h1>
      <div class="sub">Tu membresía y actividad en el gimnasio.</div>
    </div>
  </header>

  {#if loading}
    <div class="empty">Cargando tu membresía…</div>
  {:else if error}
    <div class="alert error">{error}</div>
    <button class="btn sm" type="button" onclick={load}>Reintentar</button>
  {:else if data}
    {#if needPhotos}
      <div class="alert warn">
        Todavía no cargaste fotos para el ingreso facial. <a class="link" href="/socio/perfil">Cargar fotos</a>
      </div>
    {/if}

    {#if !medicalComplete}
      <div class="alert warn">
        Completá tu historia clínica (enfermedades y medicación).
        <a class="link" href="/socio/perfil#historia-clinica">Completar ahora</a>
      </div>
    {/if}

    <section class="card">
      <div class="person" style="margin-bottom:14px">
        {#if avatarUrl}
          <img class="avatar lg" src={avatarUrl} alt="Foto de perfil" />
        {:else}
          <div class="avatar lg">{initials(profile)}</div>
        {/if}
        <div class="meta">
          <h2>{displayName()}</h2>
          <div class="sub">{profile?.email}</div>
          <div class="tag-row" style="margin-top:6px">
            <span class="badge">{profile?.role === 'SOCIO' ? 'Socio' : profile?.role}</span>
            {#if profile?.dni}<span class="badge">DNI {profile.dni}</span>{/if}
          </div>
        </div>
      </div>

      <div class="row between">
        <div>
          <div class="sub">Membresía</div>
          <h2>{membership?.planName || 'Sin plan activo'}</h2>
        </div>
        <span class="badge {state.badge}">{state.label}</span>
      </div>

      {#if membership}
        <div class="dl" style="margin-top:14px">
          <dt>Inicio</dt><dd>{dateOnly(membership.startsOn)}</dd>
          <dt>Vencimiento</dt><dd>{dateOnly(membership.endsOn)}</dd>
          <dt>Días restantes</dt><dd>{Math.max(0, member?.daysLeft ?? 0)}</dd>
        </div>
        <div class="progress" style="margin-top:12px">
          <i style={'width:' + Math.max(4, Math.min(100, (member?.daysLeft ?? 0) / 30 * 100)) + '%'}></i>
        </div>
        {#if member?.state === 'grace'}
          <p class="note" style="margin-top:8px">Estás dentro del período de gracia. Regularizá tu pago para seguir ingresando.</p>
        {:else if member?.state === 'expired'}
          <p class="note" style="margin-top:8px">Tu membresía venció. Renovála para volver a ingresar.</p>
        {/if}
      {:else}
        <p class="dim small" style="margin-top:10px">Todavía no tenés una membresía asignada.</p>
      {/if}

      <div class="actions" style="margin-top:14px">
        <a class="btn sm primary" href="/socio/pagos">Pagar o renovar</a>
        <a class="btn sm" href="/socio/rutina">Ver mi rutina</a>
        <a class="btn sm" href="/socio/ejercicios">Ver ejercicios</a>
        <a class="btn sm" href="/socio/asistencias">Ver asistencias</a>
      </div>
    </section>

    <div class="grid" style="margin-top:12px">
      <div class="stat">
        <div class="k">Visitas totales</div>
        <div class="n">{data.visits.length}</div>
        <div class="h">últimos ingresos</div>
      </div>
      <div class="stat">
        <div class="k">Último ingreso</div>
        <div class="n" style="font-size:1.05rem">{data.visits[0] ? dateTime(data.visits[0].checkInAt) : '—'}</div>
      </div>
      <div class="stat">
        <div class="k">Pagos aprobados</div>
        <div class="n">{data.payments.filter(p => p.status === 'approved').length}</div>
        <div class="h">últimos movimientos</div>
      </div>
      <div class="stat">
        <div class="k">Entrenamientos</div>
        <div class="n">{data.progress?.finishedSessions ?? 0}</div>
        <div class="h">{data.progress?.volumeKg ? `${Math.round(data.progress.volumeKg)} kg movidos` : 'sesiones terminadas'}</div>
      </div>
    </div>

    <section class="section">
      <h2>Últimos ingresos</h2>
      <a class="link small" href="/socio/asistencias">Ver todo</a>
    </section>
    {#if data.visits.length}
      <div class="table-wrap">
        <table class="tbl">
          <thead><tr><th>Ingreso</th><th>Salida</th><th>Permanencia</th><th>Método</th></tr></thead>
          <tbody>
            {#each data.visits as visit}
              <tr>
                <td>{dateTime(visit.checkInAt)}</td>
                <td>{visit.checkOutAt ? dateTime(visit.checkOutAt) : 'Dentro'}</td>
                <td>{duration(visit.checkInAt, visit.checkOutAt)}</td>
                <td class="muted">{visit.methodIn === 'facial' ? 'Facial' : 'Manual'}</td>
              </tr>
            {/each}
          </tbody>
        </table>
      </div>
    {:else}
      <div class="empty">Todavía no registraste ingresos.</div>
    {/if}

    <section class="section">
      <h2>Últimos pagos</h2>
      <a class="link small" href="/socio/pagos">Ver todo</a>
    </section>
    {#if data.payments.length}
      <div class="table-wrap">
        <table class="tbl">
          <thead><tr><th>Fecha</th><th>Plan</th><th>Medio</th><th>Estado</th><th class="num">Monto</th></tr></thead>
          <tbody>
            {#each data.payments as payment}
              <tr>
                <td>{dateTime(payment.createdAt)}</td>
                <td>{payment.planName || '—'}</td>
                <td class="muted">{METHOD_LABEL[payment.method] || payment.method}</td>
                <td><span class="badge {PAYMENT_STATUS[payment.status]?.badge}">{PAYMENT_STATUS[payment.status]?.label || payment.status}</span></td>
                <td class="num">{money(payment.amountCents)}</td>
              </tr>
            {/each}
          </tbody>
        </table>
      </div>
    {:else}
      <div class="empty">Sin pagos registrados.</div>
    {/if}
  {/if}
</main>
