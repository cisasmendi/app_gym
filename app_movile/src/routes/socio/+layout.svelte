<script>
  import RoleNav from '../../lib/components/gym/RoleNav.svelte'

  let { children } = $props()

  const items = [
    { href: '/socio', label: 'Mi membresía' },
    { href: '/socio/rutina', label: 'Rutina' },
    { href: '/socio/ejercicios', label: 'Ejercicios' },
    { href: '/socio/pagos', label: 'Pagos' },
    { href: '/socio/asistencias', label: 'Asistencias' },
    { href: '/socio/perfil', label: 'Perfil y fotos' },
  ]
</script>

<RoleNav {items} />
{@render children()}
