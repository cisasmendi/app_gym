<script>
  import { page } from '$app/state'

  let { items = [] } = $props()

  const activeHref = $derived.by(() => {
    const path = page.url.pathname
    let best = null
    for (const item of items || []) {
      const href = item.href
      const matches = href === '/' ? path === '/' : (path === href || path.startsWith(href + '/'))
      if (matches && (!best || href.length > best.length)) best = href
    }
    return best
  })

  const isOn = href => href === activeHref
</script>

<nav class="nav-tabs" aria-label="Secciones">
  {#each items as item}
    <a href={item.href} class:on={isOn(item.href)}>{item.label}</a>
  {/each}
</nav>
