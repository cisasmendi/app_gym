<script>
  import RoleNav from '../../lib/components/gym/RoleNav.svelte'

  let { children } = $props()

  const items = [
    { href: '/admin', label: 'Panel' },
    { href: '/admin/socios', label: 'Socios' },
    { href: '/admin/planes', label: 'Planes' },
    { href: '/admin/cobros', label: 'Cobros' },
    { href: '/admin/caja', label: 'Caja' },
    { href: '/admin/gastos', label: 'Gastos' },
    { href: '/admin/inventario', label: 'Inventario' },
    { href: '/admin/managers', label: 'Managers' },
    { href: '/admin/trainers', label: 'Trainers' },
  ]
</script>

<RoleNav {items} />
{@render children()}

