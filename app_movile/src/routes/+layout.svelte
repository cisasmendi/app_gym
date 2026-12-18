<script>
  import '../app.css'
  import { onMount } from 'svelte'
  import { goto } from '$app/navigation'
  import { auth, logout, refreshMe, selectGym } from '../lib/stores/auth.js'
  import { setUnauthorizedHandler } from '../lib/api/client.js'
  import { clearSession, isSessionIdle, touchSession } from '../lib/api/session.js'
  import { initDeepLinks } from '../lib/native/deeplinks.js'
  import { initPush } from '../lib/native/push.js'

  let { children } = $props()

  const ROLE_LABEL = {
    ADMIN: 'Administrador',
    MANAGER: 'Manager',
    TRAINER: 'Trainer',
    SOCIO: 'Socio',
    OWNER: 'Owner',
  }

  function displayName (user) {
    if (!user) return ''
    return [user.firstName, user.lastName].filter(Boolean).join(' ') || user.email || ''
  }

  let signingOut = $state(false)

  async function handleLogout () {
    signingOut = true
    await logout()
    signingOut = false
    await goto('/login')
  }

  onMount(() => {
    setUnauthorizedHandler(() => {
      goto('/login')
    })
    const checkIdle = () => {
      if (isSessionIdle()) {
        clearSession()
        goto('/login', { replaceState: true })
      }
    }
    const onActivity = () => touchSession()
    const activityEvents = ['pointerdown', 'keydown', 'touchstart']
    for (const name of activityEvents) window.addEventListener(name, onActivity, { passive: true })
    const onVisibility = () => {
      if (document.visibilityState === 'visible') {
        if (isSessionIdle()) checkIdle()
        else touchSession()
      }
    }
    document.addEventListener('visibilitychange', onVisibility)
    const idleTimer = setInterval(checkIdle, 60 * 1000)
    const stopLinks = initDeepLinks(path => { goto(path) })
    refreshMe().then(() => {
      if (typeof window !== 'undefined' && window.Capacitor?.isNativePlatform?.()) {
        initPush({ onNavigate: path => goto(path) })
      }
    })
    return () => {
      clearInterval(idleTimer)
      for (const name of activityEvents) window.removeEventListener(name, onActivity)
      document.removeEventListener('visibilitychange', onVisibility)
      Promise.resolve(stopLinks).then(fn => fn?.()).catch(() => {})
    }
  })

  $effect(() => {
    if ($auth.user && $auth.activeGymId) {
      initPush({ onNavigate: path => goto(path) })
    }
  })
</script>

{#if $auth.user && !$auth.activeGymId}
  <main class="auth-wrap">
    <div class="auth-card card">
      <div class="auth-brand">openGym</div>
      <h1>Sin sede asignada</h1>
      <p class="sub" style="margin-top:8px">
        Tu cuenta no tiene una sede activa en la app móvil. Si sos owner o administrador,
        usá el backoffice para gestionar el gimnasio; si sos socio, pedí en recepción que
        activen tu membresía.
      </p>
      <div class="actions" style="margin-top:16px">
        <button class="btn sm" type="button" disabled={signingOut} onclick={handleLogout}>Salir</button>
      </div>
    </div>
  </main>
{:else}
  {#if $auth.user}
    <div class="topbar">
      <a class="brand" href={$auth.role === 'SOCIO' ? '/socio' : '/trainer'}>openGym</a>
      <div class="topbar-right">
        {#if $auth.gyms.length > 1}
          <select class="input gym-select" aria-label="Sede"
                  value={$auth.activeGymId ?? ''}
                  onchange={event => selectGym(Number(event.currentTarget.value))}>
            {#each $auth.gyms as gym}
              <option value={gym.gymId}>Sede {gym.gymId}</option>
            {/each}
          </select>
        {/if}
        <span class="badge info">{ROLE_LABEL[$auth.role] || $auth.role || ''}</span>
        <span class="who">{displayName($auth.user)}</span>
        <button class="btn sm" type="button" disabled={signingOut} onclick={handleLogout}>Salir</button>
      </div>
    </div>
  {/if}

  {#if $auth.user && $auth.activeGymId}
    {#key $auth.activeGymId}
      {@render children()}
    {/key}
  {:else}
    {@render children()}
  {/if}
{/if}
