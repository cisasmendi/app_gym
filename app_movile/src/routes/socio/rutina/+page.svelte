<script>
  import { onMount } from 'svelte'
  import { auth } from '../../../lib/stores/auth.js'
  import { apiGet, apiPost } from '../../../lib/api/client.js'
  import { dateTime, duration } from '../../../lib/gym.js'

  let loading = $state(true)
  let error = $state('')
  let notice = $state('')

  let routines = $state([])
  let routineId = $state(null)
  let routine = $state(null)
  let dayIndex = $state(0)
  let progress = $state(null)
  let session = $state(null)
  let sessionNotes = $state('')
  let starting = $state(false)
  let finishing = $state(false)

  const days = $derived(routine?.days || [])
  const day = $derived(days[dayIndex] || days[0] || null)

  function defaultReps (reps) {
    const match = String(reps ?? '').match(/\d+/)
    return match ? Number(match[0]) : ''
  }

  function defaultRpe (rpe) {
    const value = Number(rpe)
    return Number.isFinite(value) ? value : ''
  }

  function todayDayIndex (list) {
    if (!list.length) return 0
    const weekday = new Intl.DateTimeFormat('es-AR', { weekday: 'long' }).format(new Date()).toLowerCase()
    const found = list.findIndex(item => String(item.label || '').toLowerCase().includes(weekday))
    return found >= 0 ? found : 0
  }

  async function loadProgress () {
    const gymId = $auth.activeGymId
    const userId = $auth.user?.userId
    if (!gymId || !userId) return
    progress = await apiGet(`/gyms/${gymId}/socios/${userId}/progress`).catch(() => null)
  }

  async function loadRoutine (id) {
    const gymId = $auth.activeGymId
    if (!gymId || !id) return
    routine = await apiGet(`/gyms/${gymId}/routines/${id}`)
    routineId = id
    dayIndex = todayDayIndex(routine?.days || [])
  }

  async function load () {
    const gymId = $auth.activeGymId
    if (!gymId) return
    loading = true
    error = ''
    try {
      const res = await apiGet(`/gyms/${gymId}/routines`)
      routines = res?.items || []
      if (routines.length) {
        const preferred = routines.find(item => item.status === 'active') || routines[0]
        await loadRoutine(preferred.id)
      } else {
        routine = null
        routineId = null
      }
      await loadProgress()
    } catch (err) {
      error = err?.message || 'No se pudo cargar tu rutina.'
    } finally {
      loading = false
    }
  }

  async function selectRoutine (event) {
    const id = Number(event.currentTarget.value)
    session = null
    error = ''
    notice = ''
    try {
      await loadRoutine(id)
    } catch (err) {
      error = err?.message || 'No se pudo abrir la rutina.'
    }
  }

  async function startSession () {
    const gymId = $auth.activeGymId
    if (!gymId || !day || starting) return
    starting = true
    error = ''
    notice = ''
    try {
      const res = await apiPost(`/gyms/${gymId}/workout-sessions`, { routineDayId: day.id })
      const rows = []
      for (const item of day.items || []) {
        const count = Math.max(1, Number(item.sets) || 1)
        for (let n = 1; n <= count; n++) {
          rows.push({
            item,
            setNumber: n,
            reps: String(defaultReps(item.reps)),
            weightKg: '',
            rpe: String(defaultRpe(item.rpe)),
            saved: false,
            saving: false,
          })
        }
      }
      session = {
        id: res.sessionId,
        routineName: routine?.name || '',
        dayLabel: day.label || '',
        startedAt: new Date().toISOString(),
        rows,
      }
      sessionNotes = ''
    } catch (err) {
      error = err?.message || 'No se pudo iniciar la sesión.'
    } finally {
      starting = false
    }
  }

  async function recordSet (row) {
    const gymId = $auth.activeGymId
    if (!gymId || !session || row.saved || row.saving) return
    row.saving = true
    error = ''
    try {
      await apiPost(`/gyms/${gymId}/workout-sessions/${session.id}/sets`, {
        routineItemId: row.item.id,
        setNumber: row.setNumber,
        reps: row.reps === '' ? null : Number(row.reps),
        weightKg: row.weightKg === '' ? null : Number(row.weightKg),
        rpe: row.rpe === '' ? null : Number(row.rpe),
        done: true,
      })
      row.saved = true
    } catch (err) {
      error = err?.message || 'No se pudo registrar la serie.'
    } finally {
      row.saving = false
    }
  }

  async function finishSession () {
    const gymId = $auth.activeGymId
    if (!gymId || !session || finishing) return
    finishing = true
    error = ''
    notice = ''
    try {
      await apiPost(`/gyms/${gymId}/workout-sessions/${session.id}/finish`, {
        notes: sessionNotes || null,
      })
      notice = 'Sesión terminada. ¡Buen trabajo!'
      session = null
      sessionNotes = ''
      await loadProgress()
    } catch (err) {
      error = err?.message || 'No se pudo terminar la sesión.'
    } finally {
      finishing = false
    }
  }

  const savedCount = $derived((session?.rows || []).filter(row => row.saved).length)
  const totalRows = $derived((session?.rows || []).length)
  const sessionVolume = $derived((session?.rows || []).reduce((sum, row) => {
    if (!row.saved) return sum
    const reps = Number(row.reps) || 0
    const weight = Number(row.weightKg) || 0
    return sum + reps * weight
  }, 0))

  onMount(() => {
    load()
  })
</script>

<main class="page">
  <header class="hdr">
    <div>
      <h1>Mi rutina</h1>
      <div class="sub">La rutina del día, registro de series e historial de sesiones.</div>
    </div>
  </header>

  {#if notice}<div class="alert ok">{notice}</div>{/if}
  {#if error}<div class="alert error">{error}</div>{/if}

  {#if loading}
    <div class="empty">Cargando tu rutina…</div>
  {:else}
    {#if routines.length > 1}
      <div class="field" style="margin-bottom:12px">
        <label for="routineSelect">Rutina</label>
        <select id="routineSelect" class="input" value={routineId ?? ''} onchange={selectRoutine}>
          {#each routines as item}
            <option value={item.id}>{item.name} ({item.status})</option>
          {/each}
        </select>
      </div>
    {/if}

    {#if !routine}
      <div class="empty">
        <div class="ico">🏋️</div>
        Tu trainer todavía no cargó una rutina para vos.
      </div>
    {:else}
      <section class="card">
        <div class="row between">
          <div>
            <h2>{routine.name}</h2>
            {#if routine.goal}<div class="sub">{routine.goal}</div>{/if}
          </div>
          <span class="badge {routine.status === 'active' ? 'ok' : 'warn'}">{routine.status}</span>
        </div>
        {#if routine.notes}<p class="desc" style="margin-top:8px">{routine.notes}</p>{/if}
      </section>

      {#if session}
        <section class="card">
          <div class="row between">
            <div>
              <h2>Sesión en curso: {session.dayLabel}</h2>
              <div class="sub">{session.routineName}</div>
            </div>
            <span class="badge info">{savedCount}/{totalRows} series</span>
          </div>
          {#if savedCount > 0}
            <p class="note" style="margin-top:8px">Volumen registrado: {Math.round(sessionVolume)} kg</p>
          {/if}

          {#each session.rows as row (row.item.id + ':' + row.setNumber)}
            <div class="set-row">
              <div class="set-head">
                <strong>{row.item.name}</strong>
                <span class="badge">Serie {row.setNumber}</span>
                {#if row.saved}<span class="badge ok">Hecha</span>{/if}
              </div>
              <div class="sub">
                Plan: {row.item.sets || '—'} x {row.item.reps || '—'}
                {#if row.item.restSeconds} · descanso {row.item.restSeconds}s{/if}
                {#if row.item.loadNote} · {row.item.loadNote}{/if}
              </div>
              <div class="set-inputs">
                <div class="field">
                  <label for={'reps-' + row.item.id + '-' + row.setNumber}>Reps</label>
                  <input id={'reps-' + row.item.id + '-' + row.setNumber} class="input" type="number"
                         min="0" inputmode="numeric" bind:value={row.reps} disabled={row.saved} />
                </div>
                <div class="field">
                  <label for={'kg-' + row.item.id + '-' + row.setNumber}>Kg</label>
                  <input id={'kg-' + row.item.id + '-' + row.setNumber} class="input" type="number"
                         min="0" step="0.5" inputmode="decimal" placeholder="—"
                         bind:value={row.weightKg} disabled={row.saved} />
                </div>
                <div class="field">
                  <label for={'rpe-' + row.item.id + '-' + row.setNumber}>RPE</label>
                  <input id={'rpe-' + row.item.id + '-' + row.setNumber} class="input" type="number"
                         min="1" max="10" step="0.5" inputmode="decimal" placeholder="—"
                         bind:value={row.rpe} disabled={row.saved} />
                </div>
                <button class="btn sm {row.saved ? '' : 'primary'} set-btn" type="button"
                        disabled={row.saved || row.saving} onclick={() => recordSet(row)}>
                  {row.saved ? 'Registrada' : row.saving ? '…' : 'Registrar'}
                </button>
              </div>
              {#if row.item.notes}<div class="note" style="margin-top:4px">{row.item.notes}</div>{/if}
            </div>
          {/each}

          <div class="field" style="margin-top:14px">
            <label for="sessionNotes">Notas de la sesión (opcional)</label>
            <textarea id="sessionNotes" class="input" rows="2" bind:value={sessionNotes}></textarea>
          </div>
          <div class="actions" style="margin-top:12px">
            <button class="btn primary" type="button" disabled={finishing} onclick={finishSession}>
              {finishing ? 'Terminando…' : 'Terminar sesión'}
            </button>
            <button class="btn sm" type="button" onclick={() => { session = null; notice = 'Sesión descartada.' }}>
              Descartar
            </button>
          </div>
        </section>
      {:else}
        <section class="card">
          <h2>Día de hoy</h2>
          <div class="chips wrap" style="margin-top:10px" role="group" aria-label="Días de rutina">
            {#each days as item, index}
              <button type="button" class="chip" class:on={index === dayIndex}
                      onclick={() => { dayIndex = index }}>
                {item.label}
              </button>
            {/each}
          </div>

          {#if day}
            <div style="margin-top:12px">
              <strong>{day.label}</strong>
              {#if day.focus}<span class="sub"> · {day.focus}</span>{/if}
            </div>
            <div class="list" style="margin-top:10px">
              {#each day.items || [] as item (item.id)}
                <div class="item">
                  <div class="grow">
                    <span class="tt">{item.name}</span>
                    <span class="ss">
                      {item.sets || '—'} series x {item.reps || '—'}
                      {#if item.restSeconds} · descanso {item.restSeconds}s{/if}
                      {#if item.rpe} · RPE {item.rpe}{/if}
                      {#if item.machineName} · {item.machineName}{/if}
                    </span>
                    {#if item.loadNote}<span class="ss">{item.loadNote}</span>{/if}
                    {#if item.notes}<span class="ss">{item.notes}</span>{/if}
                  </div>
                </div>
              {:else}
                <div class="empty">Este día todavía no tiene ejercicios.</div>
              {/each}
            </div>
            <div class="actions" style="margin-top:14px">
              <button class="btn primary" type="button" disabled={starting || !(day.items?.length)}
                      onclick={startSession}>
                {starting ? 'Iniciando…' : 'Iniciar sesión de hoy'}
              </button>
            </div>
          {:else}
            <div class="empty" style="margin-top:12px">La rutina todavía no tiene días cargados.</div>
          {/if}
        </section>
      {/if}
    {/if}

    <section class="section">
      <h2>Historial de sesiones</h2>
    </section>
    {#if progress}
      <div class="grid">
        <div class="stat">
          <div class="k">Sesiones terminadas</div>
          <div class="n">{progress.finishedSessions ?? 0}</div>
          <div class="h">{progress.sessions ?? 0} iniciadas</div>
        </div>
        <div class="stat">
          <div class="k">Series hechas</div>
          <div class="n">{progress.doneSets ?? 0}</div>
          <div class="h">{progress.sets ?? 0} registradas</div>
        </div>
        <div class="stat">
          <div class="k">Volumen</div>
          <div class="n">{Math.round(progress.volumeKg || 0)} kg</div>
          <div class="h">series completadas</div>
        </div>
      </div>

      {#if progress.recentSessions?.length}
        <div class="table-wrap" style="margin-top:12px">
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
        <div class="empty">Todavía no registraste sesiones.</div>
      {/if}
    {:else}
      <div class="empty">Sin datos de progreso.</div>
    {/if}
  {/if}
</main>
