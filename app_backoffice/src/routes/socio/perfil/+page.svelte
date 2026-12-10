<script>
  import { dateOnly, initials, fullName, USER_STATUS } from '../../../lib/gym.js'

  let { data, form } = $props()

  const canAdd = $derived(data.faces < 5)
  const status = $derived(USER_STATUS[data.user.status] || USER_STATUS.active)
</script>

<main class="page">
  <header class="hdr">
    <div>
      <h1>Perfil y fotos</h1>
      <div class="sub">Datos personales y reconocimiento facial.</div>
    </div>
  </header>

  {#if form?.message}<div class="alert ok">{form.message}</div>{/if}
  {#if form?.error}<div class="alert error">{form.error}</div>{/if}

  {#if !data.medical?.medical_updated_at}
    <div class="alert warn">
      Completá tu historia clínica (enfermedades y medicación).
      <a class="link" href="#historia-clinica">Completar ahora</a>
    </div>
  {/if}

  <section class="card">
    <div class="person">
      {#if data.user.photo_path}
        <img class="avatar lg" src={'/uploads/' + data.user.photo_path} alt="Foto de perfil" />
      {:else}
        <div class="avatar lg">{initials(data.user)}</div>
      {/if}
      <div class="meta" style="flex:1">
        <h2>{fullName(data.user)}</h2>
        <div class="sub">{data.user.email}</div>
        <div class="tag-row" style="margin-top:8px">
          <span class="badge {status.badge}">{status.label}</span>
          <span class="badge">{data.faces} foto(s) facial(es)</span>
          <span class="badge {data.user.consent_at ? 'ok' : 'warn'}">{data.user.consent_at ? 'Consentimiento vigente' : 'Sin consentimiento'}</span>
        </div>
      </div>
    </div>
  </section>

  <section class="card">
    <h2>Reconocimiento facial</h2>
    <p class="sub" style="margin-top:6px">
      Cargá entre 3 y 5 fotos de tu rostro, de frente y con buena luz. En esta etapa las fotos se guardan localmente;
      la identificación facial automática queda pendiente de integración, por eso el ingreso manual sigue disponible.
    </p>

    {#if data.photos.length}
      <div class="photo-grid" style="margin-top:12px">
        {#each data.photos as photo}
          <img src={'/uploads/' + photo.path} alt="Foto facial" />
        {/each}
      </div>
    {:else}
      <div class="empty" style="padding:22px 10px"><div class="ico">📷</div>Todavía no cargaste fotos faciales.</div>
    {/if}

    {#if canAdd}
      <form method="POST" action="?/upload" enctype="multipart/form-data" class="stack" style="margin-top:14px">
        <div class="field">
          <label for="face">Fotos del rostro (podés elegir varias)</label>
          <input id="face" class="input" name="face" type="file" accept="image/jpeg,image/png,image/webp" multiple />
        </div>
        <div class="field">
          <label for="profile">Foto de perfil</label>
          <input id="profile" class="input" name="profile" type="file" accept="image/jpeg,image/png,image/webp" />
        </div>
        <button class="btn primary" type="submit">Guardar fotos</button>
      </form>
    {:else}
      <p class="note" style="margin-top:12px">Ya tenés el máximo de 5 fotos faciales.</p>
    {/if}

    {#if data.faces > 0}
      <form method="POST" action="?/withdraw" style="margin-top:14px">
        <button class="btn danger sm" type="submit">Retirar consentimiento y borrar fotos faciales</button>
      </form>
    {/if}
  </section>

  <section class="card">
    <h2>Datos personales</h2>
    <form method="POST" action="?/update" class="stack" style="margin-top:12px">
      <div class="form-row">
        <div class="field">
          <label for="first_name">Nombre</label>
          <input id="first_name" class="input" name="first_name" value={data.user.first_name || ''} />
        </div>
        <div class="field">
          <label for="last_name">Apellido</label>
          <input id="last_name" class="input" name="last_name" value={data.user.last_name || ''} />
        </div>
      </div>
      <div class="form-row">
        <div class="field">
          <label for="phone">Teléfono</label>
          <input id="phone" class="input" name="phone" value={data.user.phone || ''} />
        </div>
        <div class="field">
          <label for="email">Email</label>
          <input id="email" class="input" name="email" type="email" value={data.user.email || ''} />
        </div>
      </div>
      <div class="kv" style="margin-top:4px">
        <dt>DNI</dt><dd>{data.user.dni || '—'}</dd>
        <dt>Nacimiento</dt><dd>{data.user.birth_date ? dateOnly(data.user.birth_date) : '—'}</dd>
        <dt>Alta</dt><dd>{dateOnly(data.user.created_at)}</dd>
      </div>
      <button class="btn" type="submit">Guardar cambios</button>
    </form>
  </section>

  <section class="card" id="historia-clinica">
    <div class="row between">
      <h2>Historia clínica</h2>
      {#if data.medical?.medical_updated_at}
        <span class="badge ok">Actualizada {dateOnly(data.medical.medical_updated_at)}</span>
      {:else}
        <span class="badge warn">Pendiente</span>
      {/if}
    </div>
    <p class="sub" style="margin-top:6px">
      Información útil para el personal ante una emergencia o para adaptar tu entrenamiento.
      Completala aunque no tengas ninguna condición.
    </p>
    <form method="POST" action="?/medical" class="stack" style="margin-top:14px">
      <div class="field">
        <label for="medical_conditions">¿Padecés alguna enfermedad o condición?</label>
        <textarea id="medical_conditions" class="input" name="medical_conditions" rows="3"
          placeholder="Ej.: hipertensión, diabetes, asma, epilepsia, problemas cardíacos...">{data.medical?.medical_conditions || ''}</textarea>
      </div>
      <div class="field">
        <label for="medications">Medicación actual</label>
        <textarea id="medications" class="input" name="medications" rows="2"
          placeholder="Ej.: enalapril 10 mg, salbutamol a demanda...">{data.medical?.medications || ''}</textarea>
      </div>
      <div class="form-row">
        <div class="field">
          <label for="allergies">Alergias</label>
          <textarea id="allergies" class="input" name="allergies" rows="2"
            placeholder="Ej.: penicilina, látex...">{data.medical?.allergies || ''}</textarea>
        </div>
        <div class="field">
          <label for="medical_notes">Observaciones / lesiones</label>
          <textarea id="medical_notes" class="input" name="medical_notes" rows="2"
            placeholder="Ej.: lesión de rodilla derecha...">{data.medical?.medical_notes || ''}</textarea>
        </div>
      </div>
      <button class="btn primary" type="submit" style="max-width:280px">Guardar historia clínica</button>
    </form>
    <p class="note" style="margin-top:10px">
      Dato sensible: no se muestra en los listados del personal. Por ahora solo lo ve el socio;
      el acceso para emergencias por parte del personal autorizado queda para una próxima etapa.
    </p>
  </section>

  <p class="note">
    Privacidad: las fotos se guardan en el servidor local y solo las ven el socio y el personal autorizado.
    Retirar el consentimiento elimina las fotos faciales y deshabilita el acceso facial.
  </p>
</main>
