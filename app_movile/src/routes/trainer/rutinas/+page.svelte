<script>
  import { onMount } from 'svelte'
  import { page } from '$app/state'
  import { auth } from '../../../lib/stores/auth.js'
  import { apiGet, apiPost, apiPut } from '../../../lib/api/client.js'
  import { fullName, dateOnly } from '../../../lib/gym.js'

  let loading = $state(true)
  let saving = $state(false)
  let error = $state('')
  let notice = $state('')

  let socios = $state([])
  let availableItems = $state([])
  let routines = $state([])
  let socioFilter = $state('')
  let editingId = $state(null)

  function newDay (index = 0) {
    return { label: `Día ${index + 1}`, focus: '', items: [] }
  }

  function newForm (socioUserId = '') {
    return {
      socioUserId: socioUserId ? String(socioUserId) : '',
      name: '',
      goal: '',
      notes: '',
      status: 'active',
      validFrom: '',
      validUntil: '',
      days: [newDay(0)],
    }
  }

  let form = $state(newForm())

  const filteredRoutines = $derived(socioFilter
    ? routines.filter(item => String(item.socioUserId) === String(socioFilter))
    : routines)

  function resetNew (socioId = form.socioUserId) {
    editingId = null
    form = newForm(socioId || socioFilter)
    error = ''
    notice = ''
  }

  async function load () {
    const gymId = $auth.activeGymId
    if (!gymId) return
    loading = true
    error = ''
    try {
      const [usersRes, invRes, routinesRes] = await Promise.all([
        apiGet(`/gyms/${gymId}/users?role=SOCIO`),
        apiGet(`/gyms/${gymId}/exercises?available=true`),
        apiGet(`/gyms/${gymId}/routines`),
      ])
      socios = usersRes?.items || []
      availableItems = invRes?.items || []
      routines = routinesRes?.items || []
    } catch (err) {
      error = err?.message || 'No se pudieron cargar las rutinas.'
    } finally {
      loading = false
    }
  }

  async function openRoutine (id) {
    const gymId = $auth.activeGymId
    if (!gymId) return
    error = ''
    notice = ''
    try {
      const routine = await apiGet(`/gyms/${gymId}/routines/${id}`)
      editingId = routine.id
      form = {
        socioUserId: String(routine.socioUserId),
        name: routine.name || '',
        goal: routine.goal || '',
        notes: routine.notes || '',
        status: routine.status || 'draft',
        validFrom: routine.validFrom || '',
        validUntil: routine.validUntil || '',
        days: (routine.days || []).map(day => ({
          label: day.label || '',
          focus: day.focus || '',
          items: (day.items || []).map(item => ({
            gymExerciseId: item.gymExerciseId != null ? String(item.gymExerciseId) : '',
            name: item.name || '',
            machineName: item.machineName || '',
            sets: item.sets ?? '',
            reps: item.reps ?? '',
            restSeconds: item.restSeconds ?? '',
            loadNote: item.loadNote ?? '',
            tempo: item.tempo ?? '',
            rpe: item.rpe ?? '',
            notes: item.notes ?? '',
          })),
        })),
      }
      if (typeof window !== 'undefined') window.scrollTo({ top: 0, behavior: 'smooth' })
    } catch (err) {
      error = err?.message || 'No se pudo abrir la rutina.'
    }
  }

  function addDay () {
    form.days.push(newDay(form.days.length))
  }

  function removeDay (dayIndex) {
    form.days.splice(dayIndex, 1)
  }

  function addItem (dayIndex) {
    form.days[dayIndex].items.push({
      gymExerciseId: '',
      name: '',
      machineName: '',
      sets: 3,
      reps: '10',
      restSeconds: 60,
      loadNote: '',
      tempo: '',
      rpe: '',
      notes: '',
    })
  }

  function removeItem (dayIndex, itemIndex) {
    form.days[dayIndex].items.splice(itemIndex, 1)
  }

  function pickInventoryItem (item, gymExerciseId) {
    const found = availableItems.find(entry => String(entry.id) === String(gymExerciseId))
    item.gymExerciseId = String(gymExerciseId || '')
    item.name = found?.name || ''
    item.machineName = found?.machineName || ''
  }

  function toNumberOrNull (value) {
    if (value === '' || value == null) return null
    const number = Number(value)
    return Number.isFinite(number) ? number : null
  }

  async function save (event) {
    event.preventDefault()
    const gymId = $auth.activeGymId
    if (!gymId || saving) return
    error = ''
    notice = ''
    if (!form.socioUserId) {
      error = 'Elegí el socio de la rutina.'
      return
    }
    if (!form.name.trim()) {
      error = 'La rutina necesita un nombre.'
      return
    }
    for (const [dayIndex, day] of form.days.entries()) {
      if (!day.label.trim()) {
        error = `Completá el nombre del día ${dayIndex + 1}.`
        return
      }
      for (const item of day.items) {
        if (!item.gymExerciseId) {
          error = `Elegí un ejercicio del inventario en "${day.label}".`
          return
        }
      }
    }
    const payload = {
      socioUserId: Number(form.socioUserId),
      name: form.name.trim(),
      goal: form.goal.trim() || null,
      notes: form.notes.trim() || null,
      status: form.status,
      validFrom: form.validFrom || null,
      validUntil: form.validUntil || null,
      days: form.days.map((day, index) => ({
        label: day.label.trim(),
        focus: day.focus.trim() || null,
        position: index,
        items: day.items.map(item => ({
          gymExerciseId: Number(item.gymExerciseId),
          sets: toNumberOrNull(item.sets),
          reps: item.reps === '' || item.reps == null ? null : String(item.reps),
          restSeconds: toNumberOrNull(item.restSeconds),
          loadNote: item.loadNote || null,
          tempo: item.tempo || null,
          rpe: item.rpe === '' || item.rpe == null ? null : String(item.rpe),
          notes: item.notes || null,
        })),
      })),
    }
    saving = true
    try {
      let saved
      if (editingId) {
        saved = await apiPut(`/gyms/${gymId}/routines/${editingId}`, payload)
        notice = 'Rutina actualizada.'
      } else {
        saved = await apiPost(`/gyms/${gymId}/routines`, payload)
        notice = 'Rutina creada.'
      }
      await load()
      if (saved?.id) await openRoutine(saved.id)
    } catch (err) {
      error = err?.message || 'No se pudo guardar la rutina.'
    } finally {
      saving = false
    }
  }

  function inventoryLabel (item) {
    return item.machineName ? `${item.name} · ${item.machineName}` : item.name
  }

  onMount(() => {
    const initial = page.url.searchParams.get('socioUserId')
    if (initial) {
      socioFilter = initial
      form.socioUserId = initial
    }
    load()
  })
</script>

<main class="page">
  <header class="hdr">
    <div>
      <h1>Rutinas</h1>
      <div class="sub">Editor de rutinas con ejercicios del inventario disponible de la sede.</div>
    </div>
    <button class="btn sm" type="button" onclick={() => resetNew()}>
      {editingId ? '+ Nueva rutina' : 'Limpiar formulario'}
    </button>
  </header>

  {#if notice}<div class="alert ok">{notice}</div>{/if}
  {#if error}<div class="alert error">{error}</div>{/if}

  {#if loading}
    <div class="empty">Cargando rutinas…</div>
  {:else}
    <section class="card">
      <div class="row between">
        <h2>{editingId ? `Editar rutina #${editingId}` : 'Nueva rutina'}</h2>
        <span class="badge">{availableItems.length} ejercicios disponibles</span>
      </div>

      <form class="stack" style="margin-top:12px" onsubmit={save}>
        <div class="form-row">
          <div class="field">
            <label for="routineSocio">Socio</label>
            <select id="routineSocio" class="input" bind:value={form.socioUserId} disabled={!!editingId}>
              <option value="">Elegí un socio…</option>
              {#each socios as socio}
                <option value={socio.userId}>{fullName(socio)} · {socio.email}</option>
              {/each}
            </select>
          </div>
          <div class="field">
            <label for="routineName">Nombre</label>
            <input id="routineName" class="input" bind:value={form.name}
                   placeholder="Ej.: Full body 3 días" required />
          </div>
        </div>

        <div class="form-row">
          <div class="field">
            <label for="routineGoal">Objetivo</label>
            <input id="routineGoal" class="input" bind:value={form.goal}
                   placeholder="Ej.: hipertrofia, fuerza general" />
          </div>
          <div class="field">
            <label for="routineStatus">Estado</label>
            <select id="routineStatus" class="input" bind:value={form.status}>
              <option value="draft">Borrador</option>
              <option value="active">Activa</option>
              <option value="archived">Archivada</option>
            </select>
          </div>
        </div>

        <div class="form-row">
          <div class="field">
            <label for="routineFrom">Vigente desde (opcional)</label>
            <input id="routineFrom" class="input" type="date" bind:value={form.validFrom} />
          </div>
          <div class="field">
            <label for="routineUntil">Vigente hasta (opcional)</label>
            <input id="routineUntil" class="input" type="date" bind:value={form.validUntil} />
          </div>
        </div>

        <div class="field">
          <label for="routineNotes">Notas generales</label>
          <textarea id="routineNotes" class="input" rows="2" bind:value={form.notes}></textarea>
        </div>

        {#each form.days as day, dayIndex (dayIndex)}
          <div class="card day-card">
            <div class="row between">
              <strong>Día {dayIndex + 1}</strong>
              {#if form.days.length > 1}
                <button class="btn danger sm" type="button" onclick={() => removeDay(dayIndex)}>Quitar día</button>
              {/if}
            </div>
            <div class="form-row" style="margin-top:10px">
              <div class="field">
                <label for={'dayLabel' + dayIndex}>Nombre del día</label>
                <input id={'dayLabel' + dayIndex} class="input" bind:value={day.label}
                       placeholder="Ej.: Día 1 · Pecho y tríceps" />
              </div>
              <div class="field">
                <label for={'dayFocus' + dayIndex}>Foco (opcional)</label>
                <input id={'dayFocus' + dayIndex} class="input" bind:value={day.focus}
                       placeholder="Ej.: tren superior" />
              </div>
            </div>

            <div class="stack" style="margin-top:10px">
              {#each day.items as item, itemIndex (itemIndex)}
                <div class="routine-item-editor">
                  <div class="row between">
                    <strong>Ejercicio {itemIndex + 1}</strong>
                    <button class="btn danger sm" type="button" onclick={() => removeItem(dayIndex, itemIndex)}>
                      Quitar
                    </button>
                  </div>
                  <div class="field" style="margin-top:8px">
                    <label for={'itemEx' + dayIndex + '-' + itemIndex}>Ejercicio del inventario (solo disponibles)</label>
                    <select id={'itemEx' + dayIndex + '-' + itemIndex} class="input"
                            value={item.gymExerciseId}
                            onchange={event => pickInventoryItem(item, event.currentTarget.value)}>
                      <option value="">Elegí un ejercicio…</option>
                      {#if item.gymExerciseId && !availableItems.some(entry => String(entry.id) === String(item.gymExerciseId))}
                        <option value={item.gymExerciseId}>{item.name || `#${item.gymExerciseId}`} (no disponible)</option>
                      {/if}
                      {#each availableItems as inv}
                        <option value={inv.id}>{inventoryLabel(inv)}</option>
                      {/each}
                    </select>
                  </div>
                  <div class="grid four" style="margin-top:8px">
                    <div class="field">
                      <label for={'itemSets' + dayIndex + '-' + itemIndex}>Series</label>
                      <input id={'itemSets' + dayIndex + '-' + itemIndex} class="input" type="number" min="1" bind:value={item.sets} />
                    </div>
                    <div class="field">
                      <label for={'itemReps' + dayIndex + '-' + itemIndex}>Reps</label>
                      <input id={'itemReps' + dayIndex + '-' + itemIndex} class="input" bind:value={item.reps} placeholder="8-12" />
                    </div>
                    <div class="field">
                      <label for={'itemRest' + dayIndex + '-' + itemIndex}>Descanso (s)</label>
                      <input id={'itemRest' + dayIndex + '-' + itemIndex} class="input" type="number" min="0" bind:value={item.restSeconds} />
                    </div>
                    <div class="field">
                      <label for={'itemRpe' + dayIndex + '-' + itemIndex}>RPE</label>
                      <input id={'itemRpe' + dayIndex + '-' + itemIndex} class="input" bind:value={item.rpe} placeholder="7-8" />
                    </div>
                  </div>
                  <div class="form-row" style="margin-top:8px">
                    <div class="field">
                      <label for={'itemLoad' + dayIndex + '-' + itemIndex}>Carga / nota</label>
                      <input id={'itemLoad' + dayIndex + '-' + itemIndex} class="input" bind:value={item.loadNote} placeholder="Ej.: 40 kg" />
                    </div>
                    <div class="field">
                      <label for={'itemTempo' + dayIndex + '-' + itemIndex}>Tempo</label>
                      <input id={'itemTempo' + dayIndex + '-' + itemIndex} class="input" bind:value={item.tempo} placeholder="Ej.: 3-1-2" />
                    </div>
                  </div>
                  <div class="field" style="margin-top:8px">
                    <label for={'itemNotes' + dayIndex + '-' + itemIndex}>Notas del ejercicio</label>
                    <input id={'itemNotes' + dayIndex + '-' + itemIndex} class="input" bind:value={item.notes} placeholder="Ej.: bajar controlado" />
                  </div>
                </div>
              {/each}
              <button class="btn sm" type="button" onclick={() => addItem(dayIndex)}>
                + Agregar ejercicio al día
              </button>
            </div>
          </div>
        {/each}

        <div class="actions">
          <button class="btn sm" type="button" onclick={addDay}>+ Agregar día</button>
        </div>

        <div class="actions">
          <button class="btn primary" type="submit" disabled={saving}>
            {saving ? 'Guardando…' : editingId ? 'Guardar rutina' : 'Crear rutina'}
          </button>
        </div>
      </form>
    </section>

    <section class="section">
      <div class="row between">
        <h2>Rutinas de la sede ({filteredRoutines.length})</h2>
        <select class="input" style="max-width:240px" bind:value={socioFilter} aria-label="Filtrar por socio">
          <option value="">Todos los socios</option>
          {#each socios as socio}
            <option value={socio.userId}>{fullName(socio)}</option>
          {/each}
        </select>
      </div>
    </section>

    {#if filteredRoutines.length}
      <div class="table-wrap">
        <table class="tbl">
          <thead>
            <tr><th>Rutina</th><th>Socio</th><th>Estado</th><th>Vigencia</th><th>Acciones</th></tr>
          </thead>
          <tbody>
            {#each filteredRoutines as routine (routine.id)}
              <tr>
                <td>
                  <strong>{routine.name}</strong>
                  {#if routine.goal}<div class="sub">{routine.goal}</div>{/if}
                </td>
                <td>{routine.socioName}</td>
                <td>
                  <span class="badge {routine.status === 'active' ? 'ok' : routine.status === 'archived' ? 'bad' : 'warn'}">
                    {routine.status}
                  </span>
                </td>
                <td class="muted">
                  {routine.validFrom ? dateOnly(routine.validFrom) : '—'} → {routine.validUntil ? dateOnly(routine.validUntil) : '—'}
                </td>
                <td class="actions">
                  <button class="btn sm" type="button" onclick={() => openRoutine(routine.id)}>Editar</button>
                  <a class="btn sm" href={'/trainer/sesiones?socioUserId=' + routine.socioUserId}>Progreso</a>
                </td>
              </tr>
            {/each}
          </tbody>
        </table>
      </div>
    {:else}
      <div class="empty">No hay rutinas para ese filtro.</div>
    {/if}
  {/if}
</main>
