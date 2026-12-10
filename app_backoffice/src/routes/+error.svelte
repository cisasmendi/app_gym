<script>
  import { page } from '$app/state'
</script>

<main class="page narrow" style="padding-top:60px">
  <div class="card" style="text-align:center">
    <div style="font-size:2.4rem">{page.status === 404 ? '🔍' : '⚠️'}</div>
    <h1 style="margin-top:8px">{page.status === 404 ? 'Página no encontrada' : 'Algo salió mal'}</h1>
    <p class="sub" style="margin-top:6px">{page.error?.message || 'Error inesperado.'}</p>
    <div class="actions" style="justify-content:center; margin-top:18px">
      <a class="btn sm" href="/">Volver al inicio</a>
      <a class="btn sm" href="/login">Ingresar</a>
    </div>
  </div>
</main>
