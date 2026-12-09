# Implementación — openGym Gestión

**Versión:** 0.3.0
**Fecha:** 09/12/2026
**Base:** `docs/detalle.md` (historias de usuario v1.0)

Documento técnico de lo implementado: arquitectura, modelo de datos, rutas, flujos,
seguridad, validaciones y pendientes.

---

## 1. Resumen

El repositorio pasó de ser un SPA de exploración muscular a una aplicación de gestión de
gimnasio sobre **SvelteKit 3 + SQLite**, conservando el explorador original en
`/explorador` y agregándolo al portal del socio en `/socio/ejercicios`.

Roles:

- **Administrador**: socios, planes, cobros, gastos, managers y estadísticas.
- **Manager**: control de acceso, ocupación y caja.
- **Socio**: membresía, pagos, asistencias, ejercicios, perfil e historia clínica.

---

## 2. Stack y decisiones técnicas

| Tema | Decisión |
|---|---|
| Framework | SvelteKit 3, Svelte 5 (runes) |
| Base de datos | SQLite embebido con `node:sqlite` (`DatabaseSync`) |
| Deploy | `@sveltejs/adapter-node` |
| Config de Kit | En `vite.config.js` (`sveltekit({ adapter })`); Kit 3 ya no usa `svelte.config.js` |
| Alias | `#lib/*` (Kit 3 reemplazó `$lib`) |
| SSR | Activado en toda la app; desactivado solo en `/explorador` y `/socio/ejercicios` |
| Estilos | `src/app.css` (sistema visual heredado + utilidades de gestión) |
| Sin TypeScript | Proyecto JavaScript, sin preprocesadores |

### Por qué SSR selectivo

La gestión es server-first y se puede testear/renderizar en servidor. El explorador
muscular es client-heavy (`localStorage`, `location`, efectos del mapa corporal), por eso
esas dos rutas tienen `ssr = false` en su `+page.js`.

---

## 3. Estructura

```
src/
  app.html
  app.css
  hooks.server.js              sesión -> locals.user
  lib/
    gym.js                     formato de dinero/fechas/etiquetas (cliente)
    components/gym/RoleNav.svelte
    server/
      db.js                    conexión SQLite lazy + migraciones
      schema.js                esquema + migrate()
      auth.js                  hash, login, sesiones, guards, auditoría
      gym.js                   dominio: membresías, pagos, accesos, caja, gastos, reportes
      catalog.js               catálogo openGym (SQLite)
      media.js                 media de ejercicios real o placeholder
      uploads.js               fotos de perfil/faciales
    openGym/                   módulos heredados del explorador
  routes/
    +layout.server.js          expone user al layout
    +layout.svelte             topbar + estilos
    +page.server.js            redirección por rol
    +error.svelte
    login/                     ingreso
    registro/                  alta pública de socio
    socio/                     portal del socio
    manager/                   acceso y caja
    admin/                     panel, socios, planes, cobros, gastos, managers
    explorador/                explorador muscular heredado
    exercise-media/[...path]   media real o placeholder
    uploads/[userId]/[file]    fotos protegidas por sesión
    api/lang, api/details      i18n del explorador
scripts/
  seed-db.mjs                  siembra catálogo + usuarios demo + planes
  sync-openGym.mjs             sincronización desde el frontend original
  parity.mjs
  translate-descriptions.mjs
data/
  app.db                       base SQLite (git-ignored)
  uploads/                     fotos (git-ignored)
```

---

## 4. Puesta en marcha

Requisitos: Node **22.17+** (recomendado 24).

```bash
npm install
npm run dev          # predev siembra la base si no existe
```

Producción:

```bash
npm run build
ORIGIN=http://localhost:3000 PORT=3000 node build
```

Variables:

| Variable | Uso | Default |
|---|---|---|
| `DATABASE_PATH` | ruta de SQLite | `data/app.db` |
| `UPLOAD_DIR` | fotos subidas | `data/uploads` |
| `MEDIA_DIR` | carpeta con `still/` y `clip/` | `static/exercise-media` |
| `ORIGIN` | origen público para CSRF de adapter-node | — |

`MEDIA_DIR` se lee desde `.env` (local, git-ignored) o del entorno. `.env.example` sirve
de plantilla. En esta máquina apunta a:

```env
MEDIA_DIR="D:/proyectos/mis proyectos/openGym/catalogue/media"
```

### Usuarios demo

| Rol | Usuario | Contraseña |
|---|---|---|
| Administrador | `admin` | `admin123` |
| Manager | `manager` | `manager123` |
| Socio | `usuario` | `usuario123` |

El socio demo tiene membresía Mensual activa y un pago registrado.

---

## 5. Modelo de datos

### Catálogo openGym (heredado)

- `exercises`, `exercise_i18n`, `ui_strings`, `exercise_aliases`.
- Se siembran desde `src/lib/openGym/*` con `scripts/seed-db.mjs`.
- 5.632 ejercicios, 11.264 filas i18n, 5.834 strings de UI.

### Gestión

| Tabla | Contenido |
|---|---|
| `users` | roles, datos personales, estado, bloqueo, consentimiento, historia clínica |
| `sessions` | sesiones activas con expiración deslizante |
| `settings` | gym_name, currency, grace_days, consent_version |
| `plans` | planes y precios en centavos |
| `memberships` | período `starts_on`/`ends_on` por socio |
| `payments` | cobros, estado, medio, vínculo a turno y reversión de membresía |
| `attendance` | ingresos/salidas con método |
| `access_attempts` | intentos permitidos/denegados |
| `cash_shifts` | turnos de caja, apertura/cierre y diferencias |
| `expenses` | gastos del gimnasio |
| `expense_categories` | categorías administrables |
| `recurring_expenses` | gastos recurrentes mensuales |
| `user_photos` | fotos faciales y de perfil |
| `audit_log` | acciones sensibles (altas, pagos, anulaciones, accesos, caja) |

Montos siempre en **centavos**; fechas en ISO UTC; visualización local `es-AR`.

### Historia clínica

Columnas en `users`:

- `medical_conditions`
- `medications`
- `allergies`
- `medical_notes`
- `medical_updated_at`

Se agregan a bases existentes con `migrate()` al abrir la conexión; no hace falta
resetear datos. No se incluyen en `publicUser`, por lo que no viajan en los listados de
admin/manager.

---

## 6. Autenticación y seguridad

- Contraseñas con `scrypt` + salt, comparación `timingSafeEqual`.
- Login por **usuario o email**.
- Bloqueo temporal de 15 minutos después de 5 intentos fallidos.
- Sesión en tabla `sessions`; cookie `sid` `httpOnly`, `SameSite=Lax`, `secure` bajo HTTPS.
- Expiración deslizante de 8 horas; se refresca en cada request.
- Guards:
  - `requireUser(event)` → redirige a `/login?next=...`.
  - `requireRole(event, roles)` → redirige al home del rol si no corresponde.
- Cada grupo (`/admin`, `/manager`, `/socio`) tiene `+layout.server.js` con su guard.
- Registro público de socios con consentimiento biométrico obligatorio.
- Auditoría en `audit_log`.

---

## 7. Rutas

### Públicas

| Ruta | Función |
|---|---|
| `/login` | ingreso |
| `/registro` | alta de socio |
| `/explorador` | explorador muscular heredado |
| `/exercise-media/[...path]` | media real o placeholder |
| `/uploads/[userId]/[file]` | foto protegida por sesión |
| `/api/lang/[lang]`, `/api/details` | i18n del explorador |

### Socio

| Ruta | Función |
|---|---|
| `/socio` | resumen de membresía, visitas y pagos |
| `/socio/ejercicios` | explorador de ejercicios |
| `/socio/pagos` | planes, Mercado Pago pendiente e historial |
| `/socio/asistencias` | historial con filtros |
| `/socio/perfil` | datos, fotos, consentimiento e historia clínica |

### Manager

| Ruta | Función |
|---|---|
| `/manager` | búsqueda, ingreso/salida, ocupación, intentos |
| `/manager/caja` | apertura, cobros, anulación y cierre |

### Administrador

| Ruta | Función |
|---|---|
| `/admin` | dashboard y estadísticas |
| `/admin/socios` | alta, renovación, activar/desactivar |
| `/admin/planes` | alta y edición |
| `/admin/cobros` | informe por período/medio/manager y anulaciones |
| `/admin/gastos` | gastos, categorías y recurrentes |
| `/admin/managers` | alta y activación |

---

## 8. Flujos principales

### Membresía y pagos

- `applyPlan(userId, planId)` crea o extiende la membresía y registra el pago.
- Si la membresía está vigente, el nuevo mes **se suma** al vencimiento actual.
- Si está vencida, empieza hoy.
- Un cobro en efectivo exige un turno de caja abierto.
- Anular un pago restaura el vencimiento anterior o marca la membresía como anulada.
- Precio siempre desde el plan; no se acepta monto libre en caja.

### Caja

- Apertura con efectivo inicial.
- Cobro por efectivo, tarjeta, transferencia u otro.
- Anulación dentro del turno (con motivo).
- Cierre: efectivo esperado = inicial + cobros en efectivo; se registra contado y diferencia.
- Turnos cerrados no se modifican; las correcciones las hace el administrador.

### Acceso

- `checkIn` verifica cuenta activa, membresía vigente o período de gracia.
- Registra `attendance` y `access_attempts`.
- Evita ingresos duplicados mientras haya una visita abierta.
- `checkOut` cierra la visita abierta.
- Ocupación = visitas sin salida.
- Botón **Facial (demo)** simula el método facial; no hay matching biométrico.

### Historia clínica

- Formulario en `/socio/perfil#historia-clinica`.
- Aviso en el portal si `medical_updated_at` está vacío.
- Guarda condiciones, medicación, alergias y observaciones.
- Privacidad: no se expone en listados de staff.

---

## 9. Media de ejercicios

El endpoint `/exercise-media/[...path]` busca en orden:

1. `MEDIA_DIR`
2. `static/exercise-media/`
3. `../catalogue/media/`

Si encuentra el archivo real, lo stream-ea con su MIME. Si no:

- imágenes (`still/*.webp`): placeholder SVG `200`;
- videos (`clip/*.mp4`): `204`.

Esto permite que la app funcione sin la carpeta licenciada de Gym visual y evita
errores 404 en consola.

---

## 10. Migraciones

`src/lib/server/schema.js` expone:

- `SCHEMA`: esquema completo para bases nuevas.
- `COLUMN_MIGRATIONS`: columnas agregadas después de la primera versión.
- `migrate(db)`: aplica `ALTER TABLE ... ADD COLUMN` solo si falta.

`getDb()` ejecuta `migrate()` una vez por proceso. Para cambios estructurales mayores se
recomienda pasar a un runner de migraciones (Drizzle/Prisma).

---

## 11. Validaciones realizadas

- Build de producción con adapter-node.
- Smoke test de servidor: login de los 3 roles, guards, todas las pantallas de admin,
  apertura/cierre de caja, ingreso/salida, cobro, gasto, manager, plan, Mercado Pago
  pendiente y registro de socio.
- Carga de fotos: subida, servido protegido, retiro de consentimiento y borrado.
- Navegador headless: admin y socio sin errores de runtime.
- Media real: `image/webp` y `video/mp4` servidos; 0 respuestas `>=400`.
- Historia clínica: guardado, columnas migradas y aviso de pendiente.

---

## 12. Pendientes / roadmap

1. **Mercado Pago**: checkout, webhook, suscripciones y conciliación.
2. **Reconocimiento facial real**: cámara, embeddings y umbral configurable.
3. **Emails**: invitaciones de managers, recuperación de contraseña y avisos de vencimiento.
4. **Reportes**: exportación PDF/Excel y comprobantes descargables.
5. **Gastos**: adjuntar factura (imagen/PDF).
6. **Seguridad avanzada**: 2FA, expiración configurable, cifrado en reposo.
7. **Staff**: acceso controlado a historia clínica para emergencias.
8. **Multi-sede / múltiples puertas**.
9. **Migrar a Postgres** cuando el volumen lo justifique (la capa de datos ya está
   centralizada en `src/lib/server/*`).

---

## 13. Notas de migración desde el SPA

- `src/App.svelte` y `src/main.js` fueron reemplazados por rutas de SvelteKit.
- El catálogo dejó de importarse como bundle de ~1.2 MB; ahora se carga desde SQLite.
- Los packs de i18n (~5 MB) se sirven por API en lugar de importarse.
- `exercises.js` conserva su API cliente y agrega `hydrateCatalogue(rows, aliases)`.
- `IMG_BASE`/`GIF_BASE` pasaron a rutas absolutas (`/exercise-media/...`).
- `vite.config.js` concentra la configuración de Kit; no hay `svelte.config.js`.
- El explorador quedó en `/explorador` y embebido en `/socio/ejercicios`.
