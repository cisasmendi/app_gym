<script>
  import { onMount } from 'svelte'
  import { page } from '$app/state'
  import { auth } from '../../../lib/stores/auth.js'
  import { apiGet } from '../../../lib/api/client.js'
  import { fullName, dateOnly, dateTime, duration } from '../../../lib/gym.js'

  let loading = $state(true)
  let loadingProgress = $state(false)
  let error = $state('')

  let socios = $state([])
  let socioId = $state('')
  let progress = $state(null)
  let routines = $state([])

  const selectedSocio = $derived(socios.find(item => String(item.userId) === String(socioId)) || null)

  async function loadBase () {
    const gymId = $auth.activeGymId
    if (!gymId) return
    loading = true
    error = ''
    try {
      const usersRes = await apiGet(`/gyms/${gymId}/users?role=SOCIO`)
      socios = usersRes?.items || []
      const initial = page.url.searchParams.get('socioUserId')
      if (initial && socios.some(item => String(item.userId) === String(initial))) {
        socioId = initial
      } else if (socios.length) {
        socioId = String(socios[0].userId)
      }
      if (socioId) await loadProgress()
    } catch (err) {
      error = err?.message || 'No se pudieron cargar los socios.'
    } finally {
      loading = false
    }
  }

  async function loadProgress () {
    const gymId = $auth.activeGymId
    if (!gymId || !socioId) return
    loadingProgress = true
    error = ''
    try {
      const [progressRes, routinesRes] = await Promise.all([
        apiGet(`/gyms/${gymId}/socios/${socioId}/progress`),
        apiGet(`/gyms/${gymId}/routines?socioUserId=${socioId}`),
      ])
      progress = progressRes
      routines = routinesRes?.items || []
    } catch (err) {
      error = err?.message || 'No se pudo cargar el progreso.'
      progress = null
      routines = []
    } finally {
      loadingProgress = false
    }
  }

  function selectSocio (event) {
    socioId = event.currentTarget.value
    loadProgress()
  }

  onMount(() => {
    loadBase()
  })
</script>

<main class="page">
  <header class="hdr">
    <div>
      <h1>Seguimiento</h1>
      <div class="sub">Progreso y sesiones de tus socios.</div>
    </div>
  </header>

  {#if error}<div class="alert error">{error}</div>{/if}

  {#if loading}
    <div class="empty">Cargando socios…</div>
  {:else}
    <section class="card">
      <div class="field">
        <label for="progressSocio">Socio</label>
        <select id="progressSocio" class="input" value={socioId} onchange={selectSocio}>
          {#each socios as socio}
            <option value={socio.userId}>{fullName(socio)} · {socio.email}</option>
          {/each}
        </select>
      </div>
      {#if selectedSocio}
        <p class="note" style="margin-top:8px">
          {selectedSocio.dni ? `DNI ${selectedSocio.dni} · ` : ''}Estado: {selectedSocio.status}
        </p>
      {/if}
    </section>

    {#if !socios.length}
      <div class="empty">No hay socios cargados en la sede.</div>
    {:else if loadingProgress}
      <div class="empty">Cargando progreso…</div>
    {:else if progress}
      <div class="grid">
        <div class="stat">
          <div class="k">Sesiones terminadas</div>
          <div class="n">{progress.finishedSessions ?? 0}</div>
          <div class="h">{progress.sessions ?? 0} iniciadas</div>
        </div>
        <div class="stat">
          <div class="k">Series realizadas</div>
          <div class="n">{progress.doneSets ?? 0}</div>
          <div class="h">{progress.sets ?? 0} registradas</div>
        </div>
        <div class="stat">
          <div class="k">Volumen acumulado</div>
          <div class="n">{Math.round(progress.volumeKg || 0)} kg</div>
          <div class="h">reps × kg en series hechas</div>
        </div>
      </div>

      <section class="section">
        <h2>Últimas sesiones</h2>
      </section>
      {#if progress.recentSessions?.length}
        <div class="table-wrap">
          <table class="tbl">
            <thead><tr><th>Inicio</th><th>Duración</th><th>Estado</th><th>Notas</th></tr></thead>
            <tbody>
              {#each progress.recentSessions as item (item.id)}
                <tr>
                  <td>{dateTime(item.startedAt)}</td>
                  <td>{duration(item.startedAt, item.finishedAt)}</td>
                  <td>
                    {#if item.finishedAt}
                      <span class="badge ok">Terminada</span>
                    {:else}
                      <span class="badge warn">Sin terminar</span>
                    {/if}
                  </td>
                  <td class="muted">{item.notes || '—'}</td>
                </tr>
              {/each}
            </tbody>
          </table>
        </div>
      {:else}
        <div class="empty">El socio todavía no registró sesiones.</div>
      {/if}

      <section class="section">
        <div class="row between">
          <h2>Rutinas del socio ({routines.length})</h2>
          <a class="btn sm" href={'/trainer/rutinas?socioUserId=' + socioId}>Ir al editor</a>
        </div>
      </section>
      {#if routines.length}
        <div class="table-wrap">
          <table class="tbl">
            <thead><tr><th>Rutina</th><th>Objetivo</th><th>Estado</th><th>Vigencia</th></tr></thead>
            <tbody>
              {#each routines as routine (routine.id)}
                <tr>
                  <td><strong>{routine.name}</strong></td>
                  <td class="muted">{routine.goal || '—'}</td>
                  <td>
                    <span class="badge {routine.status === 'active' ? 'ok' : routine.status === 'archived' ? 'bad' : 'warn'}">
                      {routine.status}
                    </span>
                  </td>
                  <td class="muted">
                    {routine.validFrom ? dateOnly(routine.validFrom) : '—'} → {routine.validUntil ? dateOnly(routine.validUntil) : '—'}
                  </td>
                </tr>
              {/each}
            </tbody>
          </table>
        </div>
      {:else}
        <div class="empty">El socio no tiene rutinas asignadas.</div>
      {/if}
    {/if}
  {/if}
</main>
