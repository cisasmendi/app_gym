<script>
  import { onMount } from 'svelte'
  import { auth } from '../../lib/stores/auth.js'
  import { apiGet, apiPost } from '../../lib/api/client.js'
  import { fullName, dateOnly } from '../../lib/gym.js'

  let loading = $state(true)
  let error = $state('')
  let notice = $state('')

  let assignments = $state([])
  let socios = $state([])
  let trainers = $state([])
  let search = $state('')
  let socioUserId = $state('')
  let trainerUserId = $state('')
  let saving = $state(false)

  const isTrainer = $derived($auth.role === 'TRAINER')
  const myAssignments = $derived(isTrainer
    ? assignments.filter(item => item.trainerUserId === $auth.user?.userId)
    : assignments)
  const assignedActive = $derived(new Set(myAssignments.filter(item => item.active).map(item => item.socioUserId)))
  const filteredSocios = $derived(socios.filter(socio => {
    const q = search.trim().toLowerCase()
    if (!q) return true
    return [socio.firstName, socio.lastName, socio.email, socio.dni]
      .some(value => String(value || '').toLowerCase().includes(q))
  }))

  async function load () {
    const gymId = $auth.activeGymId
    if (!gymId) return
    loading = true
    error = ''
    try {
      const [assignRes, usersRes, trainersRes] = await Promise.all([
        apiGet(`/gyms/${gymId}/trainer-assignments`),
        apiGet(`/gyms/${gymId}/users?role=SOCIO`),
        apiGet(`/gyms/${gymId}/trainers`).catch(() => ({ items: [] })),
      ])
      assignments = assignRes?.items || []
      socios = usersRes?.items || []
      trainers = trainersRes?.items || []
      if (isTrainer) trainerUserId = String($auth.user?.userId || '')
      else if (!trainerUserId && trainers.length) trainerUserId = String(trainers[0].userId)
      if (!socioUserId && socios.length) socioUserId = String(socios[0].userId)
    } catch (err) {
      error = err?.message || 'No se pudieron cargar los socios.'
    } finally {
      loading = false
    }
  }

  async function assign (event) {
    event.preventDefault()
    const gymId = $auth.activeGymId
    if (!gymId || saving) return
    const socioId = Number(socioUserId)
    const trainerId = isTrainer ? $auth.user?.userId : Number(trainerUserId)
    if (!socioId || !trainerId) {
      error = 'Elegí un socio y un trainer.'
      return
    }
    saving = true
    error = ''
    notice = ''
    try {
      await apiPost(`/gyms/${gymId}/trainer-assignments`, {
        trainerUserId: trainerId,
        socioUserId: socioId,
        active: true,
      })
      notice = 'Socio asignado.'
      await load()
    } catch (err) {
      error = err?.message || 'No se pudo asignar el socio.'
    } finally {
      saving = false
    }
  }

  async function toggle (item) {
    const gymId = $auth.activeGymId
    if (!gymId) return
    error = ''
    notice = ''
    try {
      await apiPost(`/gyms/${gymId}/trainer-assignments`, {
        trainerUserId: item.trainerUserId,
        socioUserId: item.socioUserId,
        active: !item.active,
      })
      notice = item.active ? 'Asignación desactivada.' : 'Asignación reactivada.'
      await load()
    } catch (err) {
      error = err?.message || 'No se pudo actualizar la asignación.'
    }
  }

  onMount(() => {
    load()
  })
</script>

<main class="page">
  <header class="hdr">
    <div>
      <h1>Mis socios</h1>
      <div class="sub">Asignaciones trainer–socio y acceso a rutinas y seguimiento.</div>
    </div>
  </header>

  {#if notice}<div class="alert ok">{notice}</div>{/if}
  {#if error}<div class="alert error">{error}</div>{/if}

  {#if loading}
    <div class="empty">Cargando socios…</div>
  {:else}
    <section class="card">
      <h2>Asignar socio</h2>
      <form class="stack" style="margin-top:12px" onsubmit={assign}>
        <div class="form-row">
          <div class="field">
            <label for="assignSocio">Socio</label>
            <select id="assignSocio" class="input" bind:value={socioUserId}>
              {#each socios as socio}
                <option value={socio.userId}>{fullName(socio)} · {socio.email}</option>
              {/each}
            </select>
          </div>
          {#if !isTrainer}
            <div class="field">
              <label for="assignTrainer">Trainer</label>
              <select id="assignTrainer" class="input" bind:value={trainerUserId}>
                {#each trainers as trainer}
                  <option value={trainer.userId}>{fullName(trainer)}</option>
                {/each}
              </select>
            </div>
          {/if}
        </div>
        <button class="btn primary" type="submit" style="max-width:240px" disabled={saving || !socios.length}>
          {saving ? 'Asignando…' : 'Asignar socio'}
        </button>
        {#if !socios.length}<p class="note">No hay socios cargados en la sede.</p>{/if}
      </form>
    </section>

    <section class="section">
      <h2>Asignaciones {isTrainer ? 'propias' : 'de la sede'}</h2>
    </section>
    {#if myAssignments.length}
      <div class="table-wrap">
        <table class="tbl">
          <thead>
            <tr>
              <th>Socio</th>
              {#if !isTrainer}<th>Trainer</th>{/if}
              <th>Desde</th>
              <th>Estado</th>
              <th>Acciones</th>
            </tr>
          </thead>
          <tbody>
            {#each myAssignments as item (item.id)}
              <tr>
                <td>{item.socioName}</td>
                {#if !isTrainer}<td>{item.trainerName}</td>{/if}
                <td>{dateOnly(item.since)}</td>
                <td><span class="badge {item.active ? 'ok' : 'bad'}">{item.active ? 'Activa' : 'Inactiva'}</span></td>
                <td class="actions">
                  <a class="btn sm" href={'/trainer/rutinas?socioUserId=' + item.socioUserId}>Rutina</a>
                  <a class="btn sm" href={'/trainer/sesiones?socioUserId=' + item.socioUserId}>Progreso</a>
                  <button class="btn sm" type="button" onclick={() => toggle(item)}>
                    {item.active ? 'Desactivar' : 'Reactivar'}
                  </button>
                </td>
              </tr>
            {/each}
          </tbody>
        </table>
      </div>
    {:else}
      <div class="empty">Todavía no tenés socios asignados.</div>
    {/if}

    <section class="section">
      <h2>Socios de la sede</h2>
    </section>
    <div class="search-row">
      <div class="search">
        <svg viewBox="0 0 24 24" aria-hidden="true"><circle cx="11" cy="11" r="7"></circle><path d="m21 21-4.3-4.3"></path></svg>
        <input class="input" placeholder="Buscar por nombre, email o DNI…" bind:value={search} />
      </div>
    </div>
    {#if filteredSocios.length}
      <div class="table-wrap">
        <table class="tbl">
          <thead><tr><th>Nombre</th><th>Email</th><th>DNI</th><th>Estado</th><th>Rutinas</th></tr></thead>
          <tbody>
            {#each filteredSocios as socio (socio.userId)}
              <tr>
                <td>
                  {fullName(socio)}
                  {#if assignedActive.has(socio.userId)}<span class="badge ok" style="margin-left:6px">Asignado</span>{/if}
                </td>
                <td class="muted">{socio.email}</td>
                <td class="muted">{socio.dni || '—'}</td>
                <td><span class="badge {socio.status === 'active' ? 'ok' : 'warn'}">{socio.status}</span></td>
                <td class="actions">
                  <a class="btn sm" href={'/trainer/rutinas?socioUserId=' + socio.userId}>Rutinas</a>
                  <a class="btn sm" href={'/trainer/sesiones?socioUserId=' + socio.userId}>Progreso</a>
                </td>
              </tr>
            {/each}
          </tbody>
        </table>
      </div>
    {:else}
      <div class="empty">Sin socios para esa búsqueda.</div>
    {/if}
  {/if}
</main>
