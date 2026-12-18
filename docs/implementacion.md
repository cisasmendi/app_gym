# Implementación — openGym Gestión

**Versión:** 0.6.0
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
- **App móvil** (`app_movile/`): SPA SvelteKit (`adapter-static`, `ssr=false`) + Capacitor 9 (Android/iOS). Cliente HTTP propio con refresh transparente, caché del catálogo en IndexedDB, portal del socio completo y shell de trainer/inventario/rutinas. Sin servidor ni SQLite.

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
| App móvil | SvelteKit 3 SPA (`@sveltejs/adapter-static`, fallback `index.html`) + Capacitor 9.2 |
| Auth backoffice | BFF: cookies `httpOnly` `og_at`/`og_rt` + sesión firmada `sid` (HMAC) |
| Auth móvil | `X-Client: mobile`; bearer tokens en `localStorage` (`opengym.session.v1`), refresh single-flight y logout con `X-Refresh-Token` |
| Config de Kit | En `vite.config.js` (`sveltekit({ adapter })`); Kit 3 no usa `svelte.config.js` |
| Alias | `#lib/*` (Kit 3 reemplazó `$lib`) |
| SSR | Activado en el backoffice; desactivado globalmente en la app móvil (`ssr = false`) y `/explorador` del backoffice es client-heavy |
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

app_movile/
  package.json                   SPA + Capacitor; scripts dev/build/build:mobile/cap:sync/android/ios
  vite.config.js                 adapter-static fallback index.html; sin SSR
  capacitor.config.json          appId com.opengym.app, appName openGym, webDir build
  .env / .env.example            VITE_API_URL=http://localhost:8080
  scripts/cap-sync.mjs           sync Android siempre; iOS en macOS/Linux
  android/, ios/                 proyectos nativos generados por Capacitor
  src/
    lib/api/
      client.js                  apiFetch, refresh transparente, ApiError, blobs autenticados de media
      session.js                 sesión persistida, tokens, sede/rol activos, home por rol
    lib/stores/
      auth.js                    login/refresh/logout, selección de sede, guards
      inventory.js               inventario de la sede en memoria
    lib/catalog/cache.js         catálogo + lang + aliases en IndexedDB por catalog_version (offline)
    lib/catalog/index.js         bootstrap del catálogo y aplicación de idioma
    lib/native/                  camera.js, deeplinks.js, push.js (Capacitor)
    lib/openGym/                 hidratación/i18n del explorador adaptada a la API cacheada
    components/                  CatalogExplorer, ExerciseRow/Detail (mapa corporal + media), BodyMap
    routes/
      +layout.js                 guards SSR off + redirección por rol
      login/                     login contra la API (demo socio/trainer/admin)
      socio/                     panel, pagos, asistencias, ejercicios, perfil (fotos + historia clínica), rutina
      trainer/                   mis socios, inventario, rutinas (editor + picker), sesiones/progreso
      explorador/                explorador muscular con caché offline
  src/lib/server/, hooks.server.js y rutas legacy eliminados (sin SQLite ni endpoints propios)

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

App móvil (requiere el backend arriba; en emulador Android usar `http://10.0.2.2:8080`):

```powershell
cd app_movile
npm install
npm run build                 # SPA estática en build/
$env:VITE_API_URL='http://localhost:8080'
npm run dev                   # SPA en :5173
npm run build:mobile          # build + cap sync (Android en Windows; Android+iOS en macOS/Linux)
npm run cap:sync              # sincroniza ambos proyectos nativos
npm run android               # cap sync android && cap open android
npm run ios                   # solo macOS/Xcode
```

Los proyectos `android/` e `ios/` ya están generados y commiteados (con permisos de cámara/push y deep link `opengym://`). En Windows el sync de iOS se omite (`scripts/cap-sync.mjs`) porque el symlink SPM de Capacitor requiere macOS/Developer Mode; correr `npm run ios` en macOS. Variables del backoffice:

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
- Autoservicio del socio: `/api/v1/gyms/{gymId}/me` (perfil, `/medical`, `/photos`, `/consent/withdraw`);
  la app móvil consume estos endpoints y el inventario/media con blobs autenticados.
- Contrato completo de endpoints en `docs/api-backend.md`.

---

## 6. Autenticación y seguridad (backoffice y móvil)

- Login por email o username (lo resuelve el backend).
- Bloqueo temporal por intentos fallidos (lo resuelve el backend).
- Guards BFF en `lib/server/auth.js`:
  - `requireUser(event)` → redirige a `/login?next=...`.
  - `requireRole(event, roles)` → redirige al home del rol.
  - `requireOwner(event)` → exige `owners` no vacío en `/auth/me`; si no, redirige a `/admin`.
- Cada grupo (`/admin`, `/manager`, `/owner`) tiene `+layout.server.js` con su guard.
- Auditoría de acciones de negocio en el backend; el backoffice no escribe `audit_log`.
- El navegador nunca recibe el JWT en el backoffice: la cookie `og_at` es `httpOnly` y el HTML no expone tokens.
- **App móvil**: login `POST /auth/login` con `X-Client: mobile`; access+refresh en `opengym.session.v1`
  (`localStorage`, necesario para WebView Capacitor). `apiFetch` adjunta Bearer, ante 401 hace un único
  `POST /auth/refresh` (single-flight) y reintenta; logout revoca con `X-Refresh-Token`. Guards de rol
  en `src/routes/+layout.js` (`SOCIO` → `/socio`, staff → `/trainer`). Los archivos de media se piden
  como blob autenticado y se cachean por `assetId` (`getMediaBlobUrl`); nunca se expone el token en URLs.
- Reglas de alcance del backend para `SOCIO`: solo sus propios pagos, asistencias, rutinas, sesiones,
  progreso, perfil, fotos e historia clínica; cualquier `userId` ajeno → 403 (ver `docs/api-backend.md` §2).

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

### Rutas de la app móvil

| Ruta | Función |
|---|---|
| `/login` | login contra la API (demo socio/trainer/admin) |
| `/socio` | panel: membresía, pagos y asistencias recientes, estado de fotos/consulta médica |
| `/socio/pagos` | planes, pagos propios e historial de membresía |
| `/socio/asistencias` | asistencias propias por rango (semana/mes/todo) |
| `/socio/ejercicios` | explorador de ejercicios con filtros y detalle |
| `/socio/perfil` | datos personales, foto de perfil, fotos faciales (cámara/galería) e historia clínica |
| `/socio/rutina` (deep link `opengym://rutina`) | rutina del día, inicio de sesión, registro de series reps/kg/RPE, historial |
| `/explorador` | explorador muscular (mapa corporal + músculo estimulado + foto/video del inventario si existe) |
| `/trainer` | mis socios: asignaciones trainer–socio y socios de la sede |
| `/trainer/inventario` | CRUD de ejercicios de la sede con foto/video |
| `/trainer/rutinas` | editor de rutinas (días, ítems) con picker de inventario disponible |
| `/trainer/sesiones` | progreso y sesiones recientes del socio seleccionado |

Deep links aceptados: `opengym://rutina`, `/ejercicios`, `/perfil`, `/pagos` (mapeados a `/socio/*`) y prefijos `/socio`, `/trainer`, `/explorador`, `/login`. Push: token registrado en `opengym.pushToken`; cámara nativa vía `@capacitor/camera` con fallback `<input type=file>` en web.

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
- **App móvil**: el explorador (`CatalogExplorer` + `ExerciseRow`/`ExerciseDetail`) muestra el
  `BodyMap` con músculos estimulados y, si el ejercicio está en el inventario de la sede,
  la foto/video de la máquina vía blob autenticado (`getMediaBlobUrl`), cacheado por `assetId`.
  El catálogo (lite/full/lang/aliases) se guarda en IndexedDB por `catalog_version`; si falla la
  red se usa la copia cacheada (modo offline del explorador). El trainer gestiona el inventario
  en `/trainer/inventario` y las rutinas en `/trainer/rutinas` (picker solo de `available=true`).
  El socio sube fotos de perfil/faciales con `POST /me/photos` (máx 5 faciales) y retira
  consentimiento en `/socio/perfil`.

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
- Backend `mvnw -B test` (2026-12-18): 23/23 verdes — `TenantIsolationTest` (10 casos),
  `MercadoPagoSaasTest` (5: OAuth connect-url/callback, refresh de token, firma webhook MP,
  job SaaS idempotente + mora, webhook SaaS) y `F3SocioApiTest` (8: `/me`, perfil, historia
  clínica, fotos/consentimiento, aislamiento de media y alcance por rol del socio).
- App móvil F3 (2026-12-18): `npm run build` y `npm run build:mobile` OK; proyectos nativos
  `android/` e `ios/` generados con Capacitor 9.2, permisos de cámara/notificaciones y deep link
  `opengym://`. En Windows `build:mobile` sincroniza Android (iOS se sincroniza en macOS con
  `npm run ios`). CI en `.github/workflows/ci.yml` agrega job `app_movile` (`npm ci` + build).

---

## 12. Pendientes / roadmap

> Fuente de verdad del estado: `docs/plan-saas.md` §16. Resumen sincronizado (2026-12-18):

1. ~~Tests de aislamiento + CI~~: **hecho**. `TenantIsolationTest` (10), `MercadoPagoSaasTest` (5) y
   `F3SocioApiTest` (8); CI con backend (`mvnw test` + `package`), backoffice y app_movile (`npm ci` + build).
2. ~~F3 app_movile~~: **hecho (2026-12-18)**. SPA + Capacitor (Android/iOS generados), cliente de API
   con refresh transparente, caché de catálogo en IndexedDB, portal del socio completo (`/socio/*`),
   shell de trainer (`/trainer/*`), cámara, push y deep links.
3. **F5 backoffice**: falta `/admin/trainers` con gestión de trainers y asignaciones en el backoffice
   (la UI móvil de trainer/rutinas y `/socio/rutina` ya están hechas).
4. **F6 Mercado Pago/SaaS**: backend listo (firma de webhook, OAuth `code→token` + refresh,
   job SaaS, `POST /webhooks/saas`). Falta cobro automático real (preapproval) y botón OAuth en `/owner`.
5. **Backend**: exponer `audit_log`; CSRF double-submit si el backoffice usa cookies para todo.
   (Perfil/historia clínica/fotos `/me` y media de socio ya resueltos en F3.)
6. **F4 inventario móvil**: picker y media del inventario ya integrados en el explorador y editor de rutinas.
7. **F7**: PostgreSQL/RLS, S3, reportes exportables, emails, 2FA.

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

---

## 14. Notas de la migración F3 — app_movile (2026-12-18)

- **SPA + Capacitor**: `adapter-static` con fallback `index.html`, `ssr=false` global; se eliminaron
  `src/lib/server/*`, `src/hooks.server.js`, todos los `+*.server.js` y las rutas legacy `admin/`,
  `manager/`, `api/`, `exercise-media/`, `uploads/`, `registro/`, `logout/`, `scripts/` y `data/`
  de `app_movile`. `MEDIA_DIR` fuera de `.env/.env.example`; queda `VITE_API_URL`.
- **API client** (`src/lib/api/`): `apiFetch` contra `VITE_API_URL/api/v1` con Bearer, refresh
  single-flight en 401 (`POST /auth/refresh`), `ApiError`, y `getMediaBlobUrl` para streams
  autenticados. Sesión en `session.js` (`opengym.session.v1`), auth store con login/refresh/logout,
  selección de sede y home por rol. Guards en `src/routes/+layout.js`.
- **Catálogo offline** (`src/lib/catalog/`): `loadCatalogData` compara `/catalog/version`, baja
  catálogo full (`lang=en`, size 500 paginado), lite (`lang=es`), lang packs (`es`/`en`) y aliases;
  cachea en IndexedDB (`opengym-cache`) por versión y cae a la copia local si no hay red. La
  hidratación legacy (`hydrateCatalogue` con aliases) alimenta al explorador existente y sus
  traducciones se aplican con `applyLangFromData`.
- **Explorador**: `CatalogExplorer` con selector de idioma/género; `ExerciseRow`/`ExerciseDetail`
  muestran `BodyMap` + músculo estimulado y, si el ejercicio está en el inventario de la sede,
  foto/video de máquina con blob autenticado cacheado. Sin imágenes genéricas (`imgSrc`/`gifSrc`).
- **Socio**: `/socio` (panel), `/socio/pagos`, `/socio/asistencias`, `/socio/ejercicios`,
  `/socio/perfil` (PATCH perfil, PUT historia clínica, fotos perfil/faciales con cámara/galería,
  retiro de consentimiento) y `/socio/rutina` (rutina/día, sesión de hoy, series reps/kg/RPE,
  terminar sesión e historial de progreso).
- **Trainer**: `/trainer` (mis socios/asignaciones), `/trainer/inventario` (CRUD + upload
  foto/video), `/trainer/rutinas` (editor con picker solo de ejercicios `available=true`) y
  `/trainer/sesiones` (progreso y sesiones recientes).
- **Capacitor**: `capacitor.config.json` (`com.opengym.app`, `openGym`); `src/lib/native/`
  (`camera.js`, `push.js`, `deeplinks.js`). `android/` e `ios/` generados: deep link `opengym://`,
  `POST_NOTIFICATIONS` en Android, `NSCameraUsageDescription`/fotos/background remote-notification
  y callbacks de push en `AppDelegate.swift`. `build:mobile` usa `scripts/cap-sync.mjs` (Android en
  Windows; Android+iOS en macOS/Linux).
- **Backend F3**: `MeController` (`/gyms/{gymId}/me` con perfil, medical, photos, consent/withdraw),
  `MediaService.createdBy` + bloqueo de lectura de fotos `face/profile` ajenas para `SOCIO`,
  alcance por rol en `GymUsersController`/`BillingController`/`AttendanceController`/`RoutinesController`,
  `CorsConfig` (`APP_CORS_ORIGINS`). Tests: `F3SocioApiTest` (8).
