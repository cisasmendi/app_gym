<script>
  let { data, form } = $props()
</script>

<main class="page wide">
  <header class="hdr">
    <div>
      <h1>Inventario de la sede</h1>
      <div class="sub">Ejercicios disponibles, máquina y media (foto y video).</div>
    </div>
  </header>

  {#if form?.message}<div class="alert ok">{form.message}</div>{/if}
  {#if form?.error}<div class="alert error">{form.error}</div>{/if}

  <div class="grid two">
    <section class="card">
      <h2>Buscar en catálogo</h2>
      <form method="GET" class="actions" style="margin-top:12px">
        <input class="input" name="q" value={data.q} placeholder="Ej. press banca" style="flex:1" />
        <button class="btn sm" type="submit">Buscar</button>
      </form>
    </section>

    <section class="card">
      <h2>Agregar ejercicio</h2>
      <form method="POST" action="?/create" class="stack" style="margin-top:12px">
        {#if data.q}
          <div class="field">
            <label for="catalog_exercise_id">Ejercicio del catálogo</label>
            <select id="catalog_exercise_id" class="input" name="catalog_exercise_id">
              <option value="">— Ejercicio propio —</option>
              {#each data.catalog as ex}
                <option value={ex.id}>{ex.name} · {ex.bodyPart}</option>
              {/each}
            </select>
            {#if data.catalog.length === 0}<div class="sub">Sin coincidencias para «{data.q}».</div>{/if}
          </div>
        {/if}
        <div class="field">
          <label for="name">Nombre propio / override</label>
          <input id="name" class="input" name="name" placeholder="Opcional si elegís uno del catálogo" />
        </div>
        <div class="field"><label for="machine_name">Máquina</label><input id="machine_name" class="input" name="machine_name" /></div>
        <div class="field"><label for="notes">Notas</label><input id="notes" class="input" name="notes" /></div>
        <label class="small"><input type="checkbox" name="available" checked style="accent-color:var(--acc)" /> Disponible</label>
        <button class="btn primary" type="submit" style="max-width:220px">Agregar</button>
      </form>
    </section>
  </div>

  <section class="section"><h2>Ejercicios ({data.items.length})</h2></section>

  {#each data.items as item (item.id)}
    <section class="card" style="margin-top:12px">
      <div class="hdr" style="margin-bottom:8px">
        <div>
          <h2 style="margin:0">{item.name || item.machine_name || 'Ejercicio'}</h2>
          <div class="sub">{item.body_part || '—'} · {item.target || '—'} · {item.equipment || '—'}</div>
        </div>
      </div>

      <div class="grid two">
        <form method="POST" action="?/update" class="stack">
          <input type="hidden" name="id" value={item.id} />
          <div class="field"><label>Máquina</label><input class="input" name="machine_name" value={item.machine_name || ''} /></div>
          <div class="field"><label>Notas</label><input class="input" name="notes" value={item.notes || ''} /></div>
          <label class="small"><input type="checkbox" name="available" checked={item.available} style="accent-color:var(--acc)" /> Disponible</label>
          <div class="actions">
            <button class="btn sm" type="submit">Guardar</button>
          </div>
        </form>

        <div class="stack">
          <form method="POST" action="?/upload" enctype="multipart/form-data" class="stack">
            <input type="hidden" name="id" value={item.id} />
            <div class="field"><label>Foto</label><input class="input" type="file" name="photo" accept="image/*" /></div>
            <div class="field"><label>Video</label><input class="input" type="file" name="video" accept="video/*" /></div>
            <button class="btn sm" type="submit" style="max-width:180px">Subir media</button>
          </form>

          <div class="actions">
            {#if item.photo_asset_id}
              <img src={'/api/media/' + item.photo_asset_id} alt={item.name || 'Foto'} style="max-width:160px; max-height:120px; border-radius:8px; object-fit:cover" />
            {/if}
            {#if item.video_asset_id}
              <video src={'/api/media/' + item.video_asset_id} controls preload="metadata" style="max-width:200px; max-height:140px; border-radius:8px"></video>
            {/if}
          </div>

          <form method="POST" action="?/remove">
            <input type="hidden" name="id" value={item.id} />
            <button class="btn sm" type="submit">Eliminar</button>
          </form>
        </div>
      </div>
    </section>
  {:else}
    <p class="dim">La sede todavía no tiene ejercicios en inventario.</p>
  {/each}
</main>
