<script>
  import { onMount } from 'svelte'
  import { auth } from '../../../lib/stores/auth.js'
  import { inventory, loadInventory } from '../../../lib/stores/inventory.js'
  import { catalogState, ensureCatalog } from '../../../lib/catalog/index.js'
  import { allExercises, searchExercises } from '../../../lib/openGym/exercises.js'
  import { exerciseNameFor } from '../../../lib/openGym/i18n.js'
  import { apiGet, apiPost, apiPut, apiDelete, apiFetch, getMediaBlobUrl } from '../../../lib/api/client.js'
  import { dateOnly } from '../../../lib/gym.js'

  let loading = $state(true)
  let error = $state('')
  let notice = $state('')
  let saving = $state(false)
  let uploadingPhoto = $state(false)
  let uploadingVideo = $state(false)
  let editingId = $state(null)
  let deletingId = $state(null)
  let pickerQuery = $state('')
  let pickerOpen = $state(false)

  let form = $state({
    catalogExerciseId: '',
    name: '',
    machineName: '',
    available: true,
    notes: '',
    photoAssetId: null,
    videoAssetId: null,
    thumbAssetId: null,
  })

  const mediaUrls = $state({})
  const requested = new Set()
  const canDelete = $derived($auth.role === 'ADMIN')

  function requestMedia (assetId) {
    const gymId = $inventory.gymId
    if (!gymId || !assetId) return
    const key = `${gymId}:${assetId}`
    if (requested.has(key)) return
    requested.add(key)
    getMediaBlobUrl(gymId, assetId)
      .then(url => { mediaUrls[assetId] = url || '' })
      .catch(() => { mediaUrls[assetId] = '' })
  }

  $effect(() => {
    const items = $inventory.items
    if (!$inventory.gymId) return
    for (const item of items) requestMedia(item.photoAssetId || item.thumbAssetId)
  })

  $effect(() => {
    if (form.photoAssetId) requestMedia(form.photoAssetId)
    if (form.videoAssetId) requestMedia(form.videoAssetId)
  })

  const pickerItems = $derived.by(() => {
    void $catalogState.ready
    const all = allExercises({})
    if (!all.length) return []
    const query = pickerQuery.trim()
    const list = query ? searchExercises(all, query) : all
    return list.slice(0, 40)
  })

  const selectedCatalogName = $derived.by(() => {
    if (!form.catalogExerciseId) return ''
    const found = allExercises({}).find(ex => String(ex.id) === String(form.catalogExerciseId))
    return found ? exerciseNameFor(found) : `#${form.catalogExerciseId}`
  })

  function resetForm () {
    editingId = null
    form = {
      catalogExerciseId: '',
      name: '',
      machineName: '',
      available: true,
      notes: '',
      photoAssetId: null,
      videoAssetId: null,
      thumbAssetId: null,
    }
    pickerQuery = ''
    pickerOpen = false
  }

  function editItem (item) {
    editingId = item.id
    form = {
      catalogExerciseId: item.catalogExerciseId || '',
      name: item.name || '',
      machineName: item.machineName || '',
      available: !!item.available,
      notes: item.notes || '',
      photoAssetId: item.photoAssetId ?? null,
      videoAssetId: item.videoAssetId ?? null,
      thumbAssetId: item.thumbAssetId ?? null,
    }
    pickerQuery = ''
    pickerOpen = false
    if (typeof window !== 'undefined') window.scrollTo({ top: 0, behavior: 'smooth' })
  }

  function selectCatalog (ex) {
    form.catalogExerciseId = String(ex.id)
    form.name = ''
    pickerOpen = false
  }

  async function load () {
    const gymId = $auth.activeGymId
    if (!gymId) return
    loading = true
    error = ''
    try {
      await loadInventory(gymId, { force: true })
      ensureCatalog().catch(() => {})
    } catch (err) {
      error = err?.message || 'No se pudo cargar el inventario.'
    } finally {
      loading = false
    }
  }

  async function uploadMedia (kind, event) {
    const gymId = $auth.activeGymId
    const file = event.currentTarget.files?.[0]
    event.currentTarget.value = ''
    if (!gymId || !file) return
    error = ''
    notice = ''
    if (kind === 'photo') uploadingPhoto = true
    else uploadingVideo = true
    try {
      const payload = new FormData()
      payload.append('file', file)
      const info = await apiFetch(`/gyms/${gymId}/media?kind=${kind}`, {
        method: 'POST',
        body: payload,
      })
      if (kind === 'photo') form.photoAssetId = info.id
      else form.videoAssetId = info.id
      requestMedia(info.id)
      notice = kind === 'photo' ? 'Foto subida. Guardá el ejercicio para asociarla.' : 'Video subido. Guardá el ejercicio para asociarlo.'
    } catch (err) {
      error = err?.message || 'No se pudo subir el archivo.'
    } finally {
      if (kind === 'photo') uploadingPhoto = false
      else uploadingVideo = false
    }
  }

  async function save (event) {
    event.preventDefault()
    const gymId = $auth.activeGymId
    if (!gymId || saving) return
    if (!form.catalogExerciseId && !form.name.trim()) {
      error = 'Elegí un ejercicio del catálogo o ingresá un nombre propio.'
      return
    }
    saving = true
    error = ''
    notice = ''
    try {
      const payload = {
        catalogExerciseId: form.catalogExerciseId || null,
        name: form.name.trim() || null,
        machineName: form.machineName.trim() || null,
        available: !!form.available,
        notes: form.notes.trim() || null,
        photoAssetId: form.photoAssetId || null,
        videoAssetId: form.videoAssetId || null,
        thumbAssetId: form.thumbAssetId || null,
      }
      if (editingId) {
        await apiPut(`/gyms/${gymId}/exercises/${editingId}`, payload)
        notice = 'Ejercicio actualizado.'
      } else {
        await apiPost(`/gyms/${gymId}/exercises`, payload)
        notice = 'Ejercicio agregado al inventario.'
      }
      await loadInventory(gymId, { force: true })
      resetForm()
    } catch (err) {
      error = err?.message || 'No se pudo guardar el ejercicio.'
    } finally {
      saving = false
    }
  }

  async function remove (item) {
    const gymId = $auth.activeGymId
    if (!gymId || deletingId) return
    if (!confirm(`¿Borrar "${item.name}" del inventario de la sede?`)) return
    deletingId = item.id
    error = ''
    notice = ''
    try {
      await apiDelete(`/gyms/${gymId}/exercises/${item.id}`)
      notice = 'Ejercicio eliminado.'
      if (editingId === item.id) resetForm()
      await loadInventory(gymId, { force: true })
    } catch (err) {
      error = err?.message || 'No se pudo borrar el ejercicio.'
    } finally {
      deletingId = null
    }
  }

  onMount(() => {
    load()
  })
</script>

<main class="page">
  <header class="hdr">
    <div>
      <h1>Inventario de la sede</h1>
      <div class="sub">Ejercicios disponibles, máquinas, fotos y videos.</div>
    </div>
    {#if editingId}
      <button class="btn sm" type="button" onclick={resetForm}>Cancelar edición</button>
    {/if}
  </header>

  {#if notice}<div class="alert ok">{notice}</div>{/if}
  {#if error}<div class="alert error">{error}</div>{/if}

  <section class="card">
    <h2>{editingId ? 'Editar ejercicio del inventario' : 'Agregar ejercicio al inventario'}</h2>
    <form class="stack" style="margin-top:12px" onsubmit={save}>
      {#if !editingId}
        <div class="field">
          <label for="catalogSearch">Ejercicio del catálogo</label>
          {#if form.catalogExerciseId}
            <div class="row between card" style="padding:10px 12px">
              <span>{selectedCatalogName}</span>
              <button class="btn sm" type="button"
                      onclick={() => { form.catalogExerciseId = '' }}>Quitar</button>
            </div>
          {:else}
            <div class="search-row" style="margin-bottom:0">
              <div class="search">
                <svg viewBox="0 0 24 24" aria-hidden="true"><circle cx="11" cy="11" r="7"></circle><path d="m21 21-4.3-4.3"></path></svg>
                <input id="catalogSearch" class="input" placeholder="Buscar en el catálogo…" bind:value={pickerQuery}
                       onfocus={() => { pickerOpen = true }} />
              </div>
              <button class="btn sm" type="button" onclick={() => { pickerOpen = !pickerOpen }}>
                {pickerOpen ? 'Ocultar' : 'Buscar'}
              </button>
            </div>
            {#if pickerOpen}
              <div class="list" style="margin-top:8px;max-height:280px;overflow:auto">
                {#each pickerItems as ex (ex.id)}
                  <button class="item" type="button" onclick={() => selectCatalog(ex)}>
                    <span class="grow item-open">
                      <span class="tt capitalize">{exerciseNameFor(ex)}</span>
                      <span class="ss">{ex.bp} · {ex.eq}</span>
                    </span>
                  </button>
                {:else}
                  <div class="empty">
                    {$catalogState.ready ? 'Sin resultados en el catálogo.' : 'Cargando catálogo…'}
                  </div>
                {/each}
              </div>
            {/if}
          {/if}
          <span class="note">O dejalo vacío y cargá un ejercicio propio con nombre.</span>
        </div>
      {:else if form.catalogExerciseId}
        <div class="note">Ejercicio de catálogo #{form.catalogExerciseId}</div>
      {/if}

      <div class="form-row">
        <div class="field">
          <label for="invName">{form.catalogExerciseId ? 'Nombre visible (opcional)' : 'Nombre propio'}</label>
          <input id="invName" class="input" bind:value={form.name}
                 placeholder={form.catalogExerciseId ? 'Se usa el nombre del catálogo si queda vacío' : 'Ej.: Prensa de piernas inclinada'} />
        </div>
        <div class="field">
          <label for="invMachine">Máquina / modelo</label>
          <input id="invMachine" class="input" bind:value={form.machineName}
                 placeholder="Ej.: Technogym Selection 900" />
        </div>
      </div>

      <div class="field">
        <label for="invNotes">Notas / ubicación</label>
        <textarea id="invNotes" class="input" rows="2" bind:value={form.notes}
                  placeholder="Ej.: sala de fuerza, al fondo a la izquierda"></textarea>
      </div>

      <label class="check">
        <input type="checkbox" bind:checked={form.available} />
        Disponible para rutinas del trainer y socios
      </label>

      <div class="form-row">
        <div class="field">
          <label for="invPhoto">Foto de la máquina</label>
          <input id="invPhoto" class="input" type="file" accept="image/*"
                 disabled={uploadingPhoto} onchange={event => uploadMedia('photo', event)} />
          {#if editingId}<span class="note">Si no cargás una nueva, se conserva la actual.</span>{/if}
          {#if uploadingPhoto}<span class="note">Subiendo foto…</span>{/if}
          {#if form.photoAssetId && mediaUrls[form.photoAssetId]}
            <img class="detail-img" style="max-width:180px;margin-top:8px" src={mediaUrls[form.photoAssetId]} alt="Foto de la máquina" />
          {/if}
        </div>
        <div class="field">
          <label for="invVideo">Video de uso</label>
          <input id="invVideo" class="input" type="file" accept="video/*"
                 disabled={uploadingVideo} onchange={event => uploadMedia('video', event)} />
          {#if editingId}<span class="note">Si no cargás uno nuevo, se conserva el actual.</span>{/if}
          {#if uploadingVideo}<span class="note">Subiendo video…</span>{/if}
          {#if form.videoAssetId && mediaUrls[form.videoAssetId]}
            <video class="detail-img detail-video" style="max-width:220px;margin-top:8px"
                   src={mediaUrls[form.videoAssetId]} controls muted playsinline></video>
          {/if}
        </div>
      </div>

      <button class="btn primary" type="submit" style="max-width:280px" disabled={saving}>
        {saving ? 'Guardando…' : editingId ? 'Guardar cambios' : 'Agregar al inventario'}
      </button>
    </form>
  </section>

  <section class="section">
    <h2>Ejercicios cargados ({$inventory.items.length})</h2>
  </section>

  {#if loading || $inventory.loading}
    <div class="empty">Cargando inventario…</div>
  {:else if $inventory.error}
    <div class="alert error">{$inventory.error}</div>
  {:else if $inventory.items.length}
    <div class="list">
      {#each $inventory.items as item (item.id)}
        {@const assetId = item.photoAssetId || item.thumbAssetId}
        <div class="item inv-item">
          <div class="row-media">
            {#if assetId && mediaUrls[assetId]}
              <img class="thumb" src={mediaUrls[assetId]} alt="" loading="lazy" />
            {:else}
              <div class="thumb inv-noimg">Sin foto</div>
            {/if}
          </div>
          <div class="grow">
            <span class="tt capitalize">{item.name}</span>
            <span class="ss">
              {#if item.machineName}{item.machineName} · {/if}
              {item.bodyPart || '—'} · {item.equipment || '—'}
            </span>
            <span class="ss">
              {#if item.available}
                <span class="badge ok">Disponible</span>
              {:else}
                <span class="badge warn">No disponible</span>
              {/if}
              {#if item.videoAssetId}<span class="badge info" style="margin-left:6px">Video</span>{/if}
              <span class="dim"> · actualizado {dateOnly(item.updatedAt || item.createdAt)}</span>
            </span>
            {#if item.notes}<span class="ss">{item.notes}</span>{/if}
          </div>
          <div class="actions">
            <button class="btn sm" type="button" onclick={() => editItem(item)}>Editar</button>
            {#if canDelete}
              <button class="btn danger sm" type="button" disabled={deletingId === item.id}
                      onclick={() => remove(item)}>
                {deletingId === item.id ? '…' : 'Borrar'}
              </button>
            {/if}
          </div>
        </div>
      {/each}
    </div>
  {:else}
    <div class="empty">Todavía no hay ejercicios en el inventario de la sede.</div>
  {/if}
</main>
