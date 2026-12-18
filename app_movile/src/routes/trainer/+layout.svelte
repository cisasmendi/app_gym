<script>
  import RoleNav from '../../lib/components/gym/RoleNav.svelte'

  let { children } = $props()

  const items = [
    { href: '/trainer', label: 'Mis socios' },
    { href: '/trainer/inventario', label: 'Inventario' },
    { href: '/trainer/rutinas', label: 'Rutinas' },
    { href: '/trainer/sesiones', label: 'Seguimiento' },
  ]
</script>

<RoleNav {items} />
{@render children()}
