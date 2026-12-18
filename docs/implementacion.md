# Implementación — openGym Gestión

**Versión:** 0.5.0
**Fecha:** 18/12/2026
**Base:** `docs/detalle.md` (historias de usuario v1.0), `docs/plan-saas.md`, `docs/api-backend.md`

Documento técnico de lo implementado: arquitectura, autenticación BFF, rutas, flujos,
inventario/media, validaciones y pendientes.

---

## 1. Resumen

El sistema quedó dividido en dos aplicaciones desde la Fase 2:

- **Backend Spring Boot** (`backend/`): fuente de verdad y toda la lógica de negocio.
  Multi-tenant por sede (`gymId`), seguridad JWT con access + refresh rotativo y
  `TenantFilter` que revalida rol y pertenencia en cada request. Contrato en
  `docs/api-backend.md`.
- **Backoffice SvelteKit** (`app_backoffice/`): BFF con SSR. No tiene base de datos
  propia: todo pasa por HTTP contra el backend. Los tokens viven en cookies `httpOnly`;
  el navegador nunca ve el JWT.
- **App móvil** (`app_movile/`): todavía el clon heredado SvelteKit + SQLite; su
  conversión a SPA + Capacitor es F3.

Roles en el backoffice:

- **Owner**: `/owner` — sedes, Mercado Pago y suscripción SaaS.
- **Administrador**: `/admin` — panel, socios, planes, cobros, gastos, managers e inventario.
- **Manager**: `/manager` — control de acceso y caja.

El socio y el trainer no usan el backoffice (login rechazado): su interfaz es la app móvil.

---

## 2. Stack y decisiones técnicas

| Tema | Decisión |
|---|---|
| Backend | Spring Boot 4.1.3, Java 25, Maven wrapper |
| Persistencia | SQLite del backend + Flyway (`backend/data/app.db`), `ddl-auto=validate` |
| Seguridad backend | JWT access/refresh, `TenantFilter`/`TenantContext`, revalidación de rol por request |
| Backoffice | SvelteKit 3, Svelte 5 (runes), `@sveltejs/adapter-node` |
| Auth backoffice | BFF: cookies `httpOnly` `og_at`/`og_rt` + sesión firmada `sid` (HMAC) |
| Config de Kit | En `vite.config.js` (`sveltekit({ adapter })`); Kit 3 no usa `svelte.config.js` |
| Alias | `#lib/*` (Kit 3 reemplazó `$lib`) |
| SSR | Activado en el backoffice; `/explorador` es client-heavy (`ssr = false`) |
| Estilos | `src/app.css` (sistema visual heredado + utilidades de gestión) |
| Sin TypeScript | Proyecto JavaScript, sin preprocesadores |

### BFF: sesión y tokens

- `POST /login` llama `authenticate()` → `POST /auth/login` + `GET /auth/me`.
- Cookies emitidas por el BFF:
  - `og_at`: access token del backend (`httpOnly`, `SameSite=Lax`; cookie 1h, pero el JWT expira a los 15 min — `app.jwt.access-ttl` — y `apiFetch` refresca ante 401).
  - `og_rt`: refresh token (`httpOnly`, `SameSite=Lax`, 30 días).
  - `sid`: sesión propia firmada con HMAC SHA-256 `{u: userId, exp}`, deslizante 8h.
    Secreto en `SESSION_SECRET` (si falta, random por proceso → sesiones se pierden al reiniciar).
- `apiFetch(event, path, options)` agrega `Authorization: Bearer` y, ante 401, refresca con
  `POST /auth/refresh` y reintenta una vez.
- `hooks.server.js` valida `sid`, consulta `/auth/me`, resuelve sedes y arma el contexto de
  request (`runWithContext`, `AsyncLocalStorage`). Rechaza roles `socio`/`trainer`.
- Sede seleccionada en cookie `gymId` (no `httpOnly`, validada contra las sedes del usuario).
  Con más de una sede, el layout muestra un selector; con una, un badge.
- Un `OWNER` obtiene todas sus sedes vía `GET /owners/{id}/gyms` y rol efectivo `OWNER`.

---

## 3. Estructura

```
backend/
  src/main/java/com/opengym/
    auth/ catalog/ media/ inventory/ gym/ users/ billing/ attendance/
    finance/ expenses/ owner/ mp/ saas/ trainer/ tenancy/ seed/
  src/main/resources/db/migration/V1__schema.sql

app_backoffice/
  src/
    hooks.server.js            sesión BFF -> locals.user/me/gyms/gym + contexto
    lib/
      gym.js                   formato de dinero/fechas/etiquetas (cliente)
      components/gym/RoleNav.svelte
      components/ExerciseRow.svelte, ExerciseDetail.svelte
      openGym/                 módulos heredados del explorador (cliente)
      server/
        api.js                 backendFetch, cookies, AsyncLocalStorage
        auth.js                authenticate, sesión BFF, refresh, guards
        gym.js                 capa de dominio 100% API (incl. catálogo/owner/inventario)
    routes/
      +layout.server.js, +layout.svelte, +page.server.js, +error.svelte
      login/, logout/
      admin/                   +layout, panel, socios, planes, cobros, gastos,
                               managers, inventario
      manager/                 +layout, panel, caja
      owner/                   +layout, sedes + Mercado Pago + SaaS
      explorador/
      api/lang/[lang], api/details    i18n del explorador (respaldados por el catálogo del backend)
      api/media/[id]           proxy autenticado de media de la sede
  scripts/                     tools heredados del explorador (no los usa el backoffice)
  .env / .env.example          BACKEND_URL, SESSION_SECRET

app_movile/                    pendiente de F3
docs/                          api-backend.md, implementacion.md, plan-saas.md, detalle.md
```

---

## 4. Puesta en marcha

Backend (el seeding del catálogo puede tardar):

```powershell
$env:JAVA_HOME='C:\Program Files\Java\jdk-25.0.5.0.2'
cd backend
.\mvnw.cmd -B -DskipTests package
& "$env:JAVA_HOME\bin\java.exe" -jar target\backend-0.1.0.jar   # :8080
```

Backoffice:

```powershell
cd app_backoffice
npm install
npm run build
$env:BACKEND_URL='http://localhost:8080'
$env:SESSION_SECRET='<hex de 32 bytes>'
$env:ORIGIN='http://localhost:3100'; $env:PORT='3100'
node build
```

Variables del backoffice:

| Variable | Uso | Default |
|---|---|---|
| `BACKEND_URL` | URL base del backend Spring | `http://localhost:8080` |
| `SESSION_SECRET` | secreto HMAC para firmar `sid` | random por proceso |
| `ORIGIN` | origen público para CSRF de adapter-node | — |
| `PORT` | puerto de escucha | `3000` |

`node build` no carga `.env` por sí solo: pasá las variables por entorno (o usá dotenv).
Se removieron `DATABASE_PATH`, `UPLOAD_DIR` y `MEDIA_DIR` (capa SQLite/media local eliminada).

### Usuarios demo

Password `Demo1234!` (seeder del backend; gym 1, owner 1):

| Rol | Email | ID backend |
|---|---|---|
| Owner | `owner@demo.gym` | 1 |
| Admin | `admin@demo.gym` | 2 |
| Manager | `manager@demo.gym` | 3 |
| Trainer | `trainer@demo.gym` | 4 |
| Socio | `socio@demo.gym` | 5 |

El backoffice acepta owner/admin/manager; trainer y socio usan la app móvil.

---

## 5. Datos y API

- La única base es la del backend (Flyway `V1__schema.sql`): `users`, `gyms`, `gym_users`,
  `owner_users`, `owners`, `plans`, `memberships`, `payments`, `cash_shifts`, `attendance`,
  `access_attempts`, `expenses`, `expense_categories`, `recurring_expenses`,
  `media_assets`, `gym_exercises`, `routines`/`routine_days`/`routine_items`, catálogo
  (`catalog_exercises`, `catalog_exercise_i18n`, `catalog_ui_strings`, `catalog_aliases`),
  `audit_log`, entre otras.
- El backoffice no tiene base local ni migraciones.
- Catálogo global (5.632 ejercicios) servido por `/api/v1/catalog`; `GET /catalog/lang/{lang}`
  devuelve `{lang, dict, items}` (`dict` = strings de UI parseados).
- Inventario de sede: `/api/v1/gyms/{gymId}/exercises` (`GET/POST/PUT/DELETE`) y media:
  `/api/v1/gyms/{gymId}/media` (`POST` multipart, `GET /{id}` con `Range`, `DELETE /{id}`).
- Contrato completo de endpoints en `docs/api-backend.md`.

---

## 6. Autenticación y seguridad (backoffice)

- Login por email o username (lo resuelve el backend).
- Bloqueo temporal por intentos fallidos (lo resuelve el backend).
- Guards BFF en `lib/server/auth.js`:
  - `requireUser(event)` → redirige a `/login?next=...`.
  - `requireRole(event, roles)` → redirige al home del rol.
  - `requireOwner(event)` → exige `owners` no vacío en `/auth/me`; si no, redirige a `/admin`.
- Cada grupo (`/admin`, `/manager`, `/owner`) tiene `+layout.server.js` con su guard.
- Auditoría de acciones de negocio en el backend; el backoffice no escribe `audit_log`.
- El navegador nunca recibe el JWT: la cookie `og_at` es `httpOnly` y el HTML no expone tokens.

---

## 7. Rutas del backoffice

### Públicas / sesión

| Ruta | Función |
|---|---|
| `/login` | ingreso (owner/admin/manager) |
| `/logout` | cierre de sesión y revocación de refresh |
| `/explorador` | explorador muscular (requiere sesión de staff) |
| `/api/lang/[lang]`, `/api/details` | i18n del explorador respaldado por el backend |
| `/api/media/[id]` | proxy de media de la sede con token de sesión (soporta `Range`) |

### Owner

| Ruta | Función |
|---|---|
| `/owner` | consolidado del mes, listado/alta de sedes, conexión de Mercado Pago, suscripción SaaS y pagos SaaS |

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
| `/admin/inventario` | ejercicios de la sede: alta, edición, borrado y upload de foto/video |

Eliminadas en F2: `/socio/*`, `/registro`, `/exercise-media/[...path]`, `/uploads/[userId]/[file]`.

---

## 8. Flujos principales

- **Membresía y pagos**: `POST /memberships` crea/extiende membresía y registra pago;
  `GET /payments` lista con `dni` (de `gym_users`), `shiftId`, `createdBy` y nombre del
  manager; `POST /payments/{id}/void` anula.
- **Caja**: `GET /cash-shifts/current`, `POST /cash-shifts/open`, `POST /cash-shifts/{id}/close`
  (devuelve `payments`, `byMethod`, diferencia). El close expone los pagos del turno.
- **Acceso y asistencia**: `/access/scan`, `/attendance/occupancy`, `/attendance/today`,
  `/access/attempts`, check-out por asistencia.
- **Gastos**: `/expenses`, `/expense-categories`, `/expenses/recurring`,
  `/expenses/recurring/generate`.
- **Reportes**: `/reports/dashboard` (incluye `newThisMonth`, `todayVisitsCount`,
  `yesterdayVisits`, `byPlan`, `last7`, `peakHour`), `/reports/expenses`.
- **Owner**: `/owners/{id}/gyms`, `/owners/{id}/summary`, Mercado Pago
  (`/owners/{id}/mercadopago` + `connect-url` / `oauth/callback`), SaaS (`/saas/plans`,
  `/owners/{id}/subscription`, `/owners/{id}/saas-payments`).
- **Mercado Pago**: OAuth `code→token` con `state` firmado (HMAC, 10 min); tokens cifrados
  AES-GCM + `token_expires_at` y refresh automático vía `grant_type=refresh_token`.
  Webhook `POST /webhooks/mercadopago` valida `x-signature` (`ts`/`v1`, HMAC-SHA256 sobre
  `id:<ref>;request-id:<id>;ts:<ts>;`) → 401 si inválida. Sin `MP_WEBHOOK_SECRET` (dev) se acepta
  con warning. `saas_payments`/`saas_suscripción`: job diario `SaasBillingService`
  (`SAAS_BILLING_CRON`) + `POST /webhooks/saas`.
- **Catálogo**: el explorador carga `getCatalogue()` (paginado `lang=en`), `getAliases()` y
  `getLangPacks(lang)` desde el backend; `getDetails(lang)` arma instrucciones EN y
  descripciones del idioma actual.

Reglas de negocio detalladas en `docs/plan-saas.md` §8–§11.

---

## 9. Inventario y media

- `/admin/inventario` lista los ejercicios de la sede (`GET /gyms/{id}/exercises`).
- Alta: ejercicio del catálogo (búsqueda `q` sobre el catálogo cacheado) o ejercicio propio
  con nombre. Edición de máquina, notas y disponibilidad. Borrado (solo admin).
- Upload por ejercicio: `POST /gyms/{id}/media?kind=photo|video` con `multipart/form-data`
  (`file`), y luego `PUT /gyms/{id}/exercises/{exerciseId}` con `photoAssetId`/`videoAssetId`.
- La vista previa usa `/api/media/{assetId}` (proxy BFF) porque el navegador no tiene el JWT.
- Límites del backend: foto 5 MB (`image/jpeg|png|webp`), video 50 MB
  (`video/mp4|webm|quicktime`); streaming con `Range` (206).
- El catálogo global no incluye imágenes/GIF en el backend: `imgSrc`/`gifSrc` son null-safe
  y los componentes del explorador ocultan la imagen cuando no hay asset.

---

## 10. Migraciones

- Backend: Flyway (`src/main/resources/db/migration/V1__schema.sql`), `ddl-auto=validate`.
- Backoffice: sin base de datos ni migraciones (capa SQLite eliminada).

---

## 11. Validaciones realizadas (2026-12-15)

- `npm run build` (backoffice) y `mvnw package` (backend) OK.
- Smoke real con backend 8080 + backoffice 3100:
  - Login owner/admin vía BFF; cookies `sid`, `og_at`, `og_rt` con `HttpOnly`; sin JWT en HTML.
  - `/owner` 200 (sedes, Mercado Pago, suscripción); `/admin`, `/admin/inventario`,
    `/explorador` 200.
  - `/api/lang/es` con `dict` (5.834 claves); `/api/details` con instrucciones.
  - `GET /api/v1/gyms/1/payments` 200 (fix de `dni` vía `gym_users`).
  - Inventario: alta de ejercicio, upload de foto + video (200), proxy `/api/media/{id}`
    devuelve `image/jpeg` y `video/mp4`, y borrado.
- Smokes previos de la iteración: login manager, `/manager`, `/manager/caja`, socios/planes/
  cobros/gastos/managers de admin.
- Backend `mvnw -B test` (2026-12-18): 15/15 verdes — `TenantIsolationTest` (10 casos) y
  `MercadoPagoSaasTest` (5: OAuth connect-url/callback, refresh de token, firma webhook MP,
  job SaaS idempotente + mora, webhook SaaS). CI en `.github/workflows/ci.yml`.

---

## 12. Pendientes / roadmap

> Fuente de verdad del estado: `docs/plan-saas.md` §16. Resumen sincronizado (2026-12-16):

1. ~~Tests de aislamiento + CI~~: **hecho (2026-12-18)**. `backend/src/test/java/com/opengym/tenancy/TenantIsolationTest.java`
   (10 casos) y `.github/workflows/ci.yml` (backend `mvnw test` + `package`, backoffice `npm ci` + `npm run build`).
2. **F3 app_movile**: SPA + Capacitor, cliente de API, caché de catálogo, portal del socio.
   Sigue siendo el clon legado SvelteKit + SQLite.
3. **F5 trainer**: UI móvil (mis socios, inventario, editor de rutina, sesiones) y `/rutina`
   del socio; en el backoffice falta `/admin/trainers` y asignaciones en `/admin`.
4. **F6 Mercado Pago/SaaS**: backend listo (firma de webhook, OAuth `code→token` + refresh,
   job SaaS, `POST /webhooks/saas`). Falta cobro automático real (preapproval) y botón OAuth en `/owner`.
5. **Backend**: exponer `audit_log`; endpoints de media de socio (`face`/`profile`) cableados
   a `gym_users.photo_asset_id`; CSRF double-submit si el backoffice usa cookies para todo.
6. **F7**: PostgreSQL/RLS, S3, reportes exportables, emails, 2FA.
7. Reemplazar `scripts/` heredados del explorador (no los usa el backoffice actual).

---

## 13. Notas de la migración F2 (2026-12-15)

- `src/lib/server/auth.js` reescrito: `authenticate()` async contra `/auth/login` + `/auth/me`;
  cookies `httpOnly` `og_at`/`og_rt`; `sid` firmado con HMAC; `refreshSession`/`apiFetch`;
  guards `requireUser`, `requireRole`, `requireOwner`. Sin `getDb()`.
- `src/hooks.server.js`: lee `sid`, resuelve `/auth/me`, arma sedes
  (`/owners/{id}/gyms` + claims) y valida la cookie `gymId`; envuelve `resolve` en contexto.
- `src/lib/server/api.js`: `backendFetch` con JSON y `FormData`, `cookieValue`,
  `runWithContext`/`currentContext` (`AsyncLocalStorage`).
- `src/lib/server/gym.js` reescrito: usuarios, planes, membresías, pagos, accesos, caja,
  gastos, reportes, catálogo, owner/MP/SaaS, inventario y media; todo por API.
- Nuevos: `routes/owner/` (sedes + Mercado Pago + SaaS), `routes/admin/inventario/`
  (CRUD + upload foto/video), `routes/api/media/[id]/+server.js` (proxy autenticado).
- Layout: link **Mis sedes** en la topbar para owners; pestaña **Inventario** en el nav admin.
- Explorador: `getCatalogue`/`getAliases`/`getLangPacks`/`getDetails` ahora en `gym.js`
  contra `/api/v1/catalog`; `imgSrc`/`gifSrc` null-safe en `lib/openGym/exercises.js` y
  guardas `{#if}` en `ExerciseRow.svelte`/`ExerciseDetail.svelte`.
- Eliminados: `lib/server/db.js`, `schema.js`, `catalog.js`, `media.js`, `uploads.js`;
  `routes/socio/*`, `routes/registro/*`, `routes/exercise-media/*`, `routes/uploads/*`;
  `scripts/seed-db.mjs` (y `predev`/`db:seed`/`db:reset` de `package.json`).
- Backend: `CatalogController /lang/{lang}` agrega `dict`; `BillingController /payments`
  une `gym_users` para `dni` y agrega `shiftId`; `ReportsController dashboard` agrega
  `newThisMonth`, `todayVisitsCount`, `yesterdayVisits`, `byPlan`, `last7`, `peakHour`;
  `CashShiftController close` devuelve `payments` y `byMethod`.
- `.env` / `.env.example`: `SESSION_SECRET` (+ `BACKEND_URL`); se quitó `MEDIA_DIR`.
