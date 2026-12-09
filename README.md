# openGym · Gestión de gimnasio (SvelteKit + SQLite)

Aplicación local de gestión para gimnasio según `docs/detalle.md`: socios, membresías,
pagos, control de acceso, caja de managers, gastos y reportes. Corre sobre **SvelteKit 3**
con **SQLite** (`node:sqlite`) y adapter-node.

Incluye además el explorador muscular original en `/explorador` (código heredado, sin
relación con la gestión del gimnasio).

## Documentación

- Requisitos originales: `docs/detalle.md`
- Implementación técnica, modelo de datos, rutas, flujos y pendientes:
  `docs/implementacion.md`

## Requisitos y arranque

Node **22.17+** (recomendado Node 24, por `node:sqlite`).

```bash
npm install
npm run dev          # siembra data/app.db si no existe
```

Abrir http://localhost:5173.

Producción:

```bash
npm run build
ORIGIN=http://localhost:3000 PORT=3000 node build
```

`ORIGIN` es necesario para que adapter-node valide el origen de los formularios (CSRF).
En PowerShell: `$env:ORIGIN='http://localhost:3000'; $env:PORT='3000'; node build`.

## Usuarios de prueba

| Rol | Usuario | Contraseña |
|---|---|---|
| Administrador | `admin` | `admin123` |
| Manager | `manager` | `manager123` |
| Socio | `usuario` | `usuario123` |

El login acepta usuario o email. El usuario demo `usuario` ya tiene una membresía
Mensual activa y un pago registrado para poder probar las pantallas.

## Qué está implementado

### Autenticación y seguridad
- Login por usuario/email + contraseña (hash `scrypt`).
- Sesiones en SQLite con cookie `httpOnly`, expiración deslizante de 8 h.
- Bloqueo de 15 minutos tras 5 intentos fallidos.
- Guards por rol en servidor (`admin`, `manager`, `socio`) y en cada layout.
- Registro público de socios con consentimiento biométrico.
- Auditoría en `audit_log` de altas, pagos, anulaciones, accesos y caja.

### Socio (`/socio`)
- Mi membresía: plan, estado (activa / por vencer / gracia / vencida), vencimiento y días.
- Pagos: planes disponibles, historial y comprobantes visibles.
- Mercado Pago: crea un pago **pendiente** (integración real pendiente).
- Asistencias: historial con filtros por semana, mes o todo.
- Ejercicios: explorador muscular con catálogo completo, filtros por músculo, grupo,
  búsqueda, equipamiento y detalle con descripción, pasos y estímulo muscular.
- Perfil: datos personales, foto de perfil, 3–5 fotos faciales, retiro de consentimiento
  (borra las fotos faciales) y estado de la cuenta.
- Historia clínica: enfermedades/condiciones, medicación, alergias y observaciones; aviso
  en el portal si está incompleta. Dato sensible, fuera de los listados de staff.

### Manager (`/manager`)
- Panel de acceso: búsqueda por nombre/DNI/email, ingreso manual y salida.
- Ingreso facial **simulado** (demo) para socios con fotos cargadas.
- Panel de ocupación en vivo e intentos de acceso (permitidos/denegados).
- Caja: apertura con efectivo inicial, cobros en efectivo/tarjeta/transferencia/otro,
  anulación dentro del turno, cierre con efectivo contado y diferencia.
- El cobro extiende/crea la membresía; renovar antes de vencer acumula el mes nuevo.

### Administrador (`/admin`)
- Dashboard: socios activos, nuevos del mes, por vencer, vencidos, ocupación,
  ingresos/gastos/resultado del mes, asistencia de 7 días, hora pico y socios por plan.
- Socios: alta, búsqueda, renovación (transferencia/otro), activar/desactivar.
- Planes: alta y edición de nombre, precio, descripción y estado.
- Cobros: informe por período, medio de pago y manager; anulación con motivo y reversión
  de la membresía.
- Gastos: alta por categoría, listado, totales, categorías administrables y gastos
  recurrentes con generación mensual.
- Managers: alta directa, activar/desactivar.

### Reglas de negocio aplicadas
- Membresía mensual calendario; renovación anticipada acumula días.
- Ingreso permitido con membresía vigente o dentro del período de gracia (3 días).
- Pagos en efectivo solo desde un turno de caja abierto de un manager.
- Registros de pagos/asistencias no se borran: los pagos se anulan con motivo.
- Fechas en UTC; visualización en hora local (`Intl`, `es-AR`).

## Pendiente / limitaciones conocidas

Estas piezas están modeladas o maquetadas, pero no integradas:

- **Mercado Pago**: no hay checkout, webhook ni suscripciones; los pagos quedan
  `pending` y no activan la membresía.
- **Reconocimiento facial real**: no hay cámara ni matching biométrico. El botón
  “Facial (demo)” simula el ingreso y registra el método `facial`.
- **Invitación por email** al crear managers y notificaciones de vencimiento.
- **Exportación a PDF/Excel** de informes y comprobantes.
- **Adjuntar facturas** (imagen/PDF) en gastos.
- **Cifrado en reposo** de fotos y plantillas faciales; hoy se guardan en
  `data/uploads/` con acceso controlado por sesión.
- **2FA** y expiración por inactividad configurable.
- **Multi-sede / múltiples puertas**.

## Estructura

```
src/hooks.server.js              sesión -> locals.user
src/lib/server/db.js             conexión SQLite (lazy, singleton)
src/lib/server/schema.js         esquema completo (catálogo + gimnasio)
src/lib/server/auth.js           hash, login, sesiones, roles, auditoría
src/lib/server/gym.js            membresías, pagos, accesos, caja, gastos, reportes
src/lib/server/uploads.js        guardado/borrado de fotos
src/lib/gym.js                   helpers de formato para el cliente
src/routes/login|registro        autenticación
src/routes/socio/...             portal del socio
src/routes/manager/...           acceso y caja
src/routes/admin/...             dashboard, socios, planes, cobros, gastos, managers
src/routes/uploads/[id]/[file]   fotos protegidas por sesión
src/routes/explorador/...        explorador muscular heredado
scripts/seed-db.mjs              siembra catálogo + usuarios demo + planes
```

## Media de ejercicios

Las imágenes y animaciones son opcionales y tienen licencia aparte del catálogo. El endpoint
`/exercise-media/[...path]` busca primero en:

1. `MEDIA_DIR` (variable de entorno),
2. `static/exercise-media/`,
3. `../catalogue/media/`.

Si encuentra el archivo real lo sirve; si no, devuelve un placeholder local para las imágenes
(`still/*.webp`) y `204` para los videos (`clip/*.mp4`). Así la app funciona sin la carpeta de
media y no aparecen errores 404 en consola.

Para usar el catálogo real, dejá la carpeta con esta forma y apuntá `MEDIA_DIR`:

```
media/
  still/0001.webp
  clip/0001.mp4
```

Los archivos de Gym visual tienen su propia licencia: no se incluyen en el repositorio.

## Base de datos

`data/app.db` (git-ignored). Tablas principales:

- `users`, `sessions`, `settings`
- `plans`, `memberships`, `payments`
- `attendance`, `access_attempts`
- `cash_shifts`, `expenses`, `expense_categories`, `recurring_expenses`
- `user_photos`, `audit_log`
- catálogo openGym: `exercises`, `exercise_i18n`, `ui_strings`, `exercise_aliases`

Las columnas nuevas se agregan automáticamente al abrir una base existente
(`migrate()` en `schema.js`); no hace falta borrar datos para actualizar.

Comandos:

```bash
npm run db:seed    # reconstruye la base desde cero
npm run db:reset   # alias
```

Variables de entorno: `DATABASE_PATH` (default `data/app.db`), `UPLOAD_DIR`
(default `data/uploads`), `MEDIA_DIR` (media del explorador).

## Migración futura a algo más profesional

- Reemplazar `node:sqlite` por Postgres + migraciones (Drizzle/Prisma). Toda la lectura
  ya está centralizada en `src/lib/server/catalog.js` y `gym.js`.
- Cambiar sesiones por un proveedor de auth (OAuth/email) y agregar 2FA.
- Integrar Mercado Pago Checkout Pro, webhooks y suscripciones.
- Servicio de reconocimiento facial (por ejemplo un microservicio con embeddings).
- Cola/worker para notificaciones y generación de reportes PDF/Excel.
- Almacenamiento de objetos cifrado para fotos y facturas.
