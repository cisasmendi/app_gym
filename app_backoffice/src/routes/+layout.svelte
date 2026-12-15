<script>
  import '../app.css'
  import { ROLE_LABEL } from '../lib/gym.js'

  let { children, data } = $props()

  const HOME = { admin: '/admin', manager: '/manager', socio: '/socio' }
  const home = $derived(data.user ? (HOME[data.user.role] || '/login') : '/login')

  function selectGym (event) {
    const id = event.currentTarget.value
    document.cookie = `gymId=${encodeURIComponent(id)}; path=/; max-age=${60 * 60 * 24 * 365}; SameSite=Lax`
    location.reload()
  }
</script>

{#if data.user}
  <div class="topbar">
    <a class="brand" href={home}>🏋️ <span>openGym</span></a>
    <div class="topbar-right">
      {#if data.gyms && data.gyms.length > 1}
        <select class="gym-select" value={data.gymId} onchange={selectGym} aria-label="Sede">
          {#each data.gyms as gym (gym.gymId)}
            <option value={gym.gymId}>{gym.name}</option>
          {/each}
        </select>
      {:else if data.gym}
        <span class="badge">{data.gym.name}</span>
      {/if}
      {#if data.owners && data.owners.length > 0}
        <a class="btn sm" href="/owner">Mis sedes</a>
      {/if}
      <span class="badge info">{ROLE_LABEL[data.user.role]}</span>
      <span class="who">{data.user.first_name || data.user.username}</span>
      <form method="POST" action="/logout">
        <button class="btn sm" type="submit">Salir</button>
      </form>
    </div>
  </div>
{/if}

{@render children()}
