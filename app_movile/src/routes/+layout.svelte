<script>
  import '../app.css'
  import { ROLE_LABEL } from '../lib/gym.js'

  let { children, data } = $props()

  const HOME = { admin: '/admin', manager: '/manager', socio: '/socio' }
  const home = $derived(data.user ? (HOME[data.user.role] || '/login') : '/login')
</script>

{#if data.user}
  <div class="topbar">
    <a class="brand" href={home}>🏋️ <span>openGym</span></a>
    <div class="topbar-right">
      <span class="badge info">{ROLE_LABEL[data.user.role]}</span>
      <span class="who">{data.user.first_name || data.user.username}</span>
      <form method="POST" action="/logout">
        <button class="btn sm" type="submit">Salir</button>
      </form>
    </div>
  </div>
{/if}

{@render children()}
