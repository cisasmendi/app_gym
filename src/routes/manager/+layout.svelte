<script>
  import RoleNav from '../../lib/components/gym/RoleNav.svelte'

  let { children } = $props()

  const items = [
    { href: '/manager', label: 'Panel de acceso' },
    { href: '/manager/caja', label: 'Caja' },
  ]
</script>

<RoleNav {items} />
{@render children()}

