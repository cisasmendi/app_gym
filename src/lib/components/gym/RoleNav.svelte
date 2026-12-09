<script>
  import { page } from '$app/state'

  let { items = [] } = $props()

  const isOn = href => {
    const path = page.url.pathname
    return href === '/' ? path === '/' : path === href || path.startsWith(href + '/')
  }
</script>

<nav class="nav-tabs" aria-label="Secciones">
  {#each items as item}
    <a href={item.href} class:on={isOn(item.href)}>{item.label}</a>
  {/each}
</nav>
