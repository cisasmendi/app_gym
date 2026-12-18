<script>
  let { data } = $props()
</script>

<main class="page">
  <header class="hdr">
    <div>
      <h1>Conexión con Mercado Pago</h1>
      <div class="sub">Resultado del callback OAuth.</div>
    </div>
  </header>

  {#if data.ok}
    <div class="alert ok">Mercado Pago quedó conectado correctamente.</div>
  {:else}
    <div class="alert error">{data.error || 'No se pudo completar la conexión.'}</div>
  {/if}
  <p style="margin-top:12px"><a class="btn sm" href="/owner">Volver a Mis sedes</a></p>
</main>
