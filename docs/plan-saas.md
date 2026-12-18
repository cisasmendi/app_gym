# Plan de arquitectura — openGym SaaS multi-gym

**Versión:** 1.0
**Fecha:** 10/12/2026
**Estado:** Plan aprobado para implementación
**Base:** `docs/detalle.md` (historias de usuario) y `docs/implementacion.md` (implementación actual en SvelteKit + SQLite)

---

## 1. Objetivo

Transformar la aplicación actual de un solo gym en un **SaaS multi-tenant**: varios propietarios, cada uno con una o varias sedes, con un backend único en Java/Spring Boot que concentra toda la lógica de negocio, y dos frontends separados (app móvil para socios y trainers, backoffice para owner, administradores y managers).

Se agrega el rol **personal trainer**, que organiza las rutinas de los socios de su sede eligiendo ejercicios del inventario real del gym, con foto de la máquina y video de uso almacenados en el backend.

---

## 2. Estado actual

> **Nota:** esta sección describe el punto de partida previo a F0 (10/12/2026). Para el estado real y vigente ver **§16**.

Línea base previa a F0:

- `app_movile/` y `app_backoffice/` eran **clones idénticos**: mismo `src`, mismo SQLite embebido (`node:sqlite`), mismo `package.json` (`opengym-gym-manager`). La separación todavía no había comenzado.
- `backend/` estaba **vacío**.
- Toda la lógica de negocio vive en `src/lib/server/*` de los fronts (`gym.js`, `auth.js`, `schema.js`, `catalog.js`, `uploads.js`, `media.js`).
- El catálogo openGym (5.632 ejercicios, 11.264 filas i18n, 5.834 strings de UI) está sembrado en `app_movile/data/app.db` por `scripts/seed-db.mjs`.
- En git, el proyecto raíz quedó borrado y las dos apps están sin trackear. **Primer paso: commit de baseline.**

---

## 3. Decisiones tomadas

| Tema | Decisión |
|---|---|
| Backend | Spring Boot 4.1.3 (Java 25), dueño de toda la lógica de negocio (plan original: Spring Boot 3.x / Java 21) |
| Base de datos | SQLite ahora → PostgreSQL más adelante |
| Aislamiento | Schema único con `gym_id` en todo dato de negocio. RLS se agrega en la fase PostgreSQL |
| Jerarquía | Owner (cuenta SaaS) → Gyms (sedes) |
| Auth | JWT access + refresh token. Backoffice como BFF con cookies server-side; móvil con Bearer |
| App móvil | Svelte SPA + Capacitor (Android/iOS) |
| Backoffice | SvelteKit con SSR, acting como BFF |
| Trainer | Rol dentro de la app móvil |
| Catálogo openGym | Se sube al backend como tabla global read-only |
| Media de ejercicios | No hay media genérica de openGym. Solo foto y video de máquina cargados por el gym |
| Inventario de sede | Una entrada por ejercicio disponible en la sede (no por unidad de máquina) |
| Video | Subida multipart + streaming con HTTP Range, sin transcodificación |
| Carga de inventario | Admin/manager en backoffice y trainer en la app móvil; borrado solo admin |
| Cobros | Mercado Pago conectado por owner (OAuth) + suscripción SaaS de la plataforma con cuenta propia |
| Datos actuales | Arranque limpio: la base SQLite queda como referencia de reglas, no se migra |

---

## 4. Estructura del repositorio

```
app_gym/
  backend/          Spring Boot: API REST, tenancy, auth, dominio, MP, storage
  app_movile/       Svelte SPA + Capacitor: socio + trainer
  app_backoffice/   SvelteKit SSR/BFF: owner + admin + manager
  docs/
```

---

## 5. Tenancy

### 5.1 Jerarquía

- **Owner**: cuenta SaaS. Tiene 1..N gyms, su suscripción a la plataforma y su conexión de Mercado Pago.
- **Gym**: sede. Todo dato de negocio cuelga de un gym: socios, planes, membresías, pagos, caja, asistencias, gastos, inventario de ejercicios, rutinas.
- **User**: identidad global (email único en todo el sistema).
- **GymUser**: relación usuario–sede con el **rol** de ese usuario en esa sede. Un socio puede pertenecer a varios gyms del mismo owner.

### 5.2 API con scope explícito

```
/api/v1/auth/...                     global
/api/v1/owners/{ownerId}/...         owner: sedes, MP, billing SaaS
/api/v1/gyms/{gymId}/...             todo lo de negocio de una sede
/api/v1/catalog/...                  catálogo global read-only
/api/v1/media/{assetId}              media autenticada
```

El `gymId` en la ruta hace la tenancy auditable y evita ambigüedad cuando un usuario tiene roles distintos en sedes distintas.

### 5.3 Enforcement sin RLS (fase SQLite)

1. `TenantFilter` resuelve el `gymId` de la ruta y valida contra los claims del JWT.
2. `TenantContext` (ThreadLocal) expone `gymId` y `ownerId` durante el request.
3. Toda entidad de negocio extiende `TenantEntity` con `gym_id` obligatorio y `@Version` para locking optimista.
4. Los repositorios filtran siempre por `gym_id`; ningún método de dominio acepta entidades sin tenant.
5. Test de aislamiento automático: un usuario del gym A no puede leer ni escribir nada del gym B, ni por ruta ni por parámetro.

### 5.4 Fase PostgreSQL

Se agrega Row-Level Security como segunda barrera:

```sql
ALTER TABLE memberships ENABLE ROW LEVEL SECURITY;
CREATE POLICY gym_isolation ON memberships
  USING (gym_id = current_setting('app.gym_id')::bigint);
```

El backend setea `app.gym_id` al abrir la transacción.

---

## 6. Autenticación y autorización

### 6.1 Emisión

- `POST /api/v1/auth/login` — email o username + contraseña. Respuesta: access token (JWT, 15 min) + refresh token (30 días, cookie `httpOnly`, `SameSite=Lax`, `Secure` bajo HTTPS).
- `POST /api/v1/auth/refresh` — rota el refresh token (el anterior queda revocado).
- `POST /api/v1/auth/logout` — revoca el refresh token.
- `GET /api/v1/auth/me` — usuario, owner, lista de gyms con rol.

Contraseñas con BCrypt (o Argon2). Bloqueo de 15 minutos tras 5 intentos fallidos, igual que hoy. `refresh_tokens` guarda el hash del token, expiración, revocación y dispositivo.

### 6.2 Claims del access token

`sub` = userId, `owners` = lista de ownerIds donde es OWNER, `gyms` = lista de `{gymId, role}`. El rol efectivo se revalida contra `gym_users` en cada request (con caché corta) para que desactivar un usuario tenga efecto inmediato.

### 6.3 Roles

| Rol | Alcance | Dónde opera |
|---|---|---|
| `OWNER` | Todas las sedes de su owner, conexión MP, suscripción SaaS | Backoffice |
| `ADMIN` | Todo lo de su sede: socios, planes, cobros, gastos, managers, trainers, inventario | Backoffice |
| `MANAGER` | Control de acceso y caja de su sede | Backoffice |
| `TRAINER` | Sus socios asignados, inventario de ejercicios, rutinas y seguimiento | App móvil |
| `SOCIO` | Su membresía, pagos, asistencias, ejercicios, perfil, rutina | App móvil |

---

## 7. Modelo de datos

Montos siempre en **centavos**. Fechas en ISO UTC; se muestran en la zona horaria del gym.

### 7.1 Identidad y tenancy

| Tabla | Columnas clave |
|---|---|
| `owners` | `id, name, slug, status, saas_plan_id, created_at` |
| `gyms` | `id, owner_id, name, slug, timezone, currency, grace_days, consent_version, address, active, created_at` |
| `users` | `id, email (único global), password_hash, first_name, last_name, phone, birth_date, status, failed_attempts, locked_until, created_at, last_login_at` |
| `owner_users` | `owner_id, user_id, role (OWNER)` |
| `gym_users` | `id, gym_id, user_id, role, dni (único por gym), status, active, consent_at, consent_version, photo_asset_id, medical_* , created_at` |
| `refresh_tokens` | `id, user_id, token_hash, expires_at, revoked_at, device, created_at` |
| `audit_log` | `id, gym_id, owner_id, user_id, action, entity, entity_id, detail, at` |

Los datos sensibles del socio (historia clínica, consentimiento) viven en `gym_users`, no en `users`, porque son por sede y no deben viajar en listados de staff.

### 7.2 Membresías y pagos

| Tabla | Columnas clave |
|---|---|
| `plans` | `id, gym_id, name, description, price_cents, active, created_at` |
| `memberships` | `id, gym_id, user_id, plan_id, starts_on, ends_on, status, created_at` |
| `payments` | `id, gym_id, user_id, membership_id, plan_id, amount_cents, method, status, provider, provider_ref, shift_id, created_by, created_at, voided_at, voided_by, void_reason, membership_prev_ends, membership_was_created` |
| `cash_shifts` | `id, gym_id, manager_id, opened_at, closed_at, opening_cents, counted_cents, expected_cents, difference_cents, status, notes` |

### 7.3 Acceso

| Tabla | Columnas clave |
|---|---|
| `attendance` | `id, gym_id, user_id, check_in_at, check_out_at, method_in, method_out, authorized_by, created_at` |
| `access_attempts` | `id, gym_id, user_id, at, method, result, message, authorized_by` |

### 7.4 Gastos

| Tabla | Columnas clave |
|---|---|
| `expense_categories` | `id, gym_id, name, active` |
| `expenses` | `id, gym_id, category_id, description, amount_cents, supplier, method, expense_date, invoice_asset_id, recurring_id, created_by, created_at` |
| `recurring_expenses` | `id, gym_id, category_id, description, amount_cents, supplier, method, day_of_month, active, created_by, created_at` |

### 7.5 Catálogo openGym (global, read-only)

| Tabla | Columnas clave |
|---|---|
| `catalog_exercises` | `id, ord, name, body_part, target, equipment, category, mg, sm, mk, nd, ds, primaries, secondaries` |
| `catalog_exercise_i18n` | `exercise_id, lang, name, description, instructions` |
| `catalog_ui_strings` | `lang, key, value` |
| `catalog_aliases` | `drawing_id, exercise_id` |
| `catalog_meta` | `version, seeded_at, exercise_count` |

**No se importan** los campos de media (`img`, `gif`, `fv`, `mv`): en la app móvil no hay media genérica de openGym.

### 7.6 Inventario de sede y media

| Tabla | Columnas clave |
|---|---|
| `gym_exercises` | `id, gym_id, catalog_exercise_id (nullable), name_override, machine_name, available, notes, photo_asset_id, video_asset_id, thumb_asset_id, created_by, created_at, updated_at` |
| `media_assets` | `id, gym_id, kind (photo\|video\|thumb\|face\|profile\|invoice), storage_key, mime, size_bytes, created_by, created_at` |

Único por `(gym_id, catalog_exercise_id)`. Una entrada por ejercicio disponible en la sede, no por unidad de máquina. `catalog_exercise_id` es nullable para permitir ejercicios propios del gym que no están en el catálogo.

### 7.7 Trainer y rutinas

| Tabla | Columnas clave |
|---|---|
| `trainer_assignments` | `id, gym_id, trainer_user_id, socio_user_id, active, since` |
| `routines` | `id, gym_id, socio_user_id, trainer_user_id, name, goal, notes, status (draft\|active\|archived), valid_from, valid_until, created_at, updated_at` |
| `routine_days` | `id, routine_id, position, label, focus` |
| `routine_items` | `id, routine_day_id, position, gym_exercise_id, sets, reps, rest_seconds, load_note, tempo, rpe, notes` |
| `workout_sessions` | `id, gym_id, socio_user_id, routine_day_id, started_at, finished_at, notes` |
| `workout_sets` | `id, session_id, routine_item_id, set_number, reps, weight_kg, rpe, done` |

`routine_items.gym_exercise_id` es FK real: el backend valida que el ejercicio pertenezca al mismo gym del socio y esté `available`. No hace falta snapshot de nombre: se resuelve por join, y el backoffice puede ver rutinas completas.

### 7.8 Mercado Pago y billing SaaS

| Tabla | Columnas clave |
|---|---|
| `mp_connections` | `id, owner_id, mp_user_id, access_token_enc, refresh_token_enc, live_mode, connected_at` |
| `saas_plans` | `id, name, price_cents, interval, features` |
| `owner_subscriptions` | `id, owner_id, saas_plan_id, status, mp_subscription_id, next_billing_at` |
| `saas_payments` | `id, owner_id, amount_cents, status, provider_ref, created_at` |

---

## 8. Catálogo openGym

### 8.1 Importación

1. Script único de export desde `app_movile/data/app.db` a JSON en `backend/src/main/resources/catalog/`: `exercises.json`, `i18n.json`, `ui_strings.json`, `aliases.json`.
2. Flyway crea el DDL. La carga de datos la hace un `CatalogSeeder` idempotente al arranque, comparando `catalog_meta.version` con la versión del recurso. Así una actualización del catálogo es un cambio de recurso, no una migración gigante de 11.000 filas.
3. El catálogo queda congelado en el backend y versionado.

### 8.2 API

```
GET /api/v1/catalog/version
GET /api/v1/catalog/exercises?lite=true
GET /api/v1/catalog/exercises?q=&bodyPart=&equipment=&page=&size=
GET /api/v1/catalog/exercises/{id}?lang=
GET /api/v1/catalog/lang/{lang}
GET /api/v1/catalog/aliases
```

El endpoint `lite` devuelve el array compacto que el explorador consume hoy en memoria (~1,1 MB de JSON, bastante menos con gzip). El paginado es para el picker de inventario del backoffice.

### 8.3 Qué se borra de los fronts

Datos: `exercises-data.js`, `exercise-muscle-map.json`, `details/*`, `instr/*`, `exercise-names/*`, `locales/*`, `exercise-aliases.js`, `catalogue-v13-ids.json`.
Scripts: `seed-db.mjs`, `sync-openGym.mjs`, `parity.mjs`, `translate-descriptions.mjs`.

Se conservan en `app_movile` los módulos de presentación: `body-geometry.js`, `body-geometry-level.js`, `body-paths.js`, `muscles.js`, `muscle-filter.js`, `compat.js`, `i18n-core.js`, `i18n.js`, `catalogue-langs.js` y los componentes del mapa corporal.

---

## 9. Inventario de sede y media

### 9.1 Flujo

1. El admin en el backoffice (o el trainer en la móvil) busca un ejercicio en el catálogo global y lo agrega al inventario de la sede, o crea uno propio del gym.
2. Sube la foto de la máquina y el video de uso.
3. Marca el ejercicio como disponible.
4. El trainer solo puede elegir ejercicios disponibles de su sede para armar rutinas.

### 9.2 Storage

Interfaz `StorageService`: `put`, `open` (con soporte de Range), `delete`, `exists`.

- Implementación actual: `LocalDiskStorage` en `data/media/{gymId}/{kind}/{assetId}`.
- Implementación futura: `S3Storage`.
- La misma abstracción sirve para fotos de socios, facturas de gastos y media de gym.

### 9.3 Límites y servido

- Foto: hasta 5 MB, `image/jpeg`, `image/png`, `image/webp`.
- Video: hasta 50 MB, `video/mp4`, `video/webm`, `video/quicktime`.
- Validación por MIME real, no por extensión.
- `GET /api/v1/media/{assetId}` responde con `Accept-Ranges: bytes`, `206 Partial Content`, `ETag` y `Cache-Control: private`. El seek en el celular funciona sin bajar el archivo completo.
- Sin transcodificación. El póster del video es opcional y lo sube el cliente; si hay `ffmpeg` disponible en el servidor, se genera automáticamente.

### 9.4 Permisos

| Acción | Roles |
|---|---|
| Crear/editar ejercicio del inventario, subir foto o video | `ADMIN`, `TRAINER` |
| Borrar media o ejercicio del inventario | `ADMIN` |
| Ver media | `SOCIO` y staff del mismo gym |

Un trainer no puede borrar la máquina que cargó otro.

---

## 10. API de negocio

Todas las rutas bajo `/api/v1/gyms/{gymId}` salvo indicación contraria.

```
POST   /auth/login | /auth/refresh | /auth/logout      GET /auth/me
GET    /owners/{ownerId}/gyms                          POST /owners/{ownerId}/gyms
POST   /owners/{ownerId}/mp/connect | /mp/callback      GET /owners/{ownerId}/mp/status
GET    /owners/{ownerId}/subscription                   POST /owners/{ownerId}/subscription
POST   /webhooks/mp/{ownerId}                          POST /webhooks/saas

GET    /users                                           POST /users
PATCH  /users/{id}                                      POST /users/{id}/activate | /deactivate
GET    /trainers                                        POST /trainer-assignments
GET    /plans                                           POST /plans   PATCH /plans/{id}
GET    /memberships                                     POST /memberships/{userId}/apply
GET    /payments                                        POST /payments   POST /payments/{id}/void
GET    /cash-shifts/current                             POST /cash-shifts/open | /close
POST   /attendance/check-in | /check-out                GET /attendance  GET /access-attempts
GET    /expenses  POST /expenses                        GET /expense-categories  POST /expense-categories
GET    /recurring-expenses  POST /recurring-expenses
GET    /reports/dashboard | /income | /expenses | /attendance

GET    /exercises                                       POST /exercises   PATCH /exercises/{id}
POST   /exercises/{id}/photo | /video                    DELETE /exercises/{id}/photo | /video
GET    /routines  POST /routines  PATCH /routines/{id}
GET    /routines/{id}  POST /routines/{id}/days  POST /routine-days/{id}/items
GET    /workout-sessions  POST /workout-sessions  POST /workout-sessions/{id}/sets
GET    /socios/{id}/progress
GET    /media/{assetId}   (fuera del scope de gym)
```

Documentación con springdoc-openapi en `/swagger-ui.html`.

---

## 11. app_movile (SPA + Capacitor)

- `adapter-static` con fallback, `ssr = false` global.
- Se eliminan `src/lib/server/*`, `src/hooks.server.js`, todos los `+page.server.js`, las rutas `admin/`, `manager/`, `exercise-media/`, `uploads/` y el `MEDIA_DIR` de `.env`.
- Nuevo `src/lib/api/` con cliente fetch, refresh transparente del access token y manejo centralizado de errores.
- Stores de auth y rol; guards del lado del cliente en `+layout.js`.
- Catálogo: se pide `lite` + `lang` a la API y se cachea en IndexedDB por `catalog_version`. Offline sigue funcionando con la caché.
- **UI del explorador**: sin imágenes genéricas. `ExerciseRow` y `ExerciseDetail` muestran el mapa corporal con el músculo estimulado y, si el ejercicio existe en el inventario de la sede, la foto y el video de la máquina del gym.
- **Nuevo**: shell de trainer (`/trainer`: mis socios, inventario de la sede, editor de rutina con picker del inventario, seguimiento de sesiones).
- **Nuevo** en socio: `/rutina` (rutina del día, marcar series con reps/kg/RPE, historial de sesiones).
- Capacitor: cámara para fotos faciales y de perfil, notificaciones push, deep links, script `build:mobile`.

---

## 12. app_backoffice (SvelteKit BFF)

- Mantiene SSR. `hooks.server.js` guarda access y refresh token en cookies `httpOnly` y refresca solo; `src/lib/server/api.js` llama al backend con Bearer. El browser nunca ve el JWT.
- Se elimina todo lo de socio, el catálogo como datos locales, las rutas `exercise-media/` y `uploads/`.
- Nuevo: selector de sede en el layout; área `/owner` (sedes, conexión de Mercado Pago, suscripción SaaS); `/admin` y `/manager` recableados a la API por `gymId`.
- Nuevo en `/admin`: inventario de ejercicios de la sede con subida de foto y video, y gestión de trainers y asignaciones.

---

## 13. Fases

### F0 — Esqueleto del backend

Proyecto Spring Boot (Java 21 en el plan; implementado con Java 25 y Spring Boot 4.1.3), dependencias (`web`, `security`, `data-jpa`, `validation`, `sqlite-jdbc`, `hibernate-community-dialects`, `flyway`, `springdoc`), `ddl-auto=validate`, Flyway con el esquema v1 completo, `TenantFilter` + `TenantContext` + `TenantEntity`, seguridad JWT con login/refresh/logout, `CatalogSeeder` con el catálogo global, seed de un owner con dos gyms y usuarios de prueba, test de aislamiento entre gyms.

**Criterio de aceptación:** login de los cinco roles, consulta del catálogo, y un test que falla si un usuario del gym A lee datos del gym B.

### F1 — Dominio núcleo

Port de `src/lib/server/gym.js` y `auth.js`: usuarios y `gym_users`, planes, membresías, pagos, caja, control de acceso, gastos, categorías, recurrentes, auditoría, reportes básicos. Todas las reglas de `docs/implementacion.md` §8.

**Criterio de aceptación:** los flujos de `docs/implementacion.md` §11 funcionan contra la API con los mismos resultados que hoy.

### F2 — Backoffice BFF

Reemplazo de la capa server de `app_backoffice` por el cliente de API. Selector de sede, área owner, inventario de ejercicios con subida de media.

**Criterio de aceptación:** ninguna ruta del backoffice toca SQLite; el browser no recibe JWT; el inventario de la sede se carga con foto y video.

### F3 — App móvil SPA + Capacitor

Conversión a SPA, cliente de API, caché del catálogo, portal del socio completo, build de Capacitor con cámara.

**Criterio de aceptación:** el socio opera membresía, pagos, asistencias, ejercicios, perfil e historia clínica contra la API; build Android e iOS generado.

### F4 — Inventario de sede

`gym_exercises` + `media_assets` + `StorageService`, subida multipart, servido con Range, permisos por rol, picker en backoffice y móvil.

**Criterio de aceptación:** un ejercicio sin foto o sin `available` no aparece en el picker del trainer; el video se puede seekear desde el celular.

### F5 — Trainer y rutinas

Asignaciones trainer–socio, rutinas con días e ítems, validación de pertenencia al gym, registro de sesiones y series del socio, vista de progreso del trainer.

**Criterio de aceptación:** el trainer no puede cargar en una rutina un ejercicio de otra sede ni uno no disponible; el socio registra una sesión completa y el trainer la ve.

### F6 — Mercado Pago y billing SaaS

Conexión OAuth por owner con tokens cifrados, checkout y suscripciones, webhooks con validación de firma e idempotencia por `provider_ref`, suscripción SaaS de la plataforma con cuenta propia.

**Criterio de aceptación:** un pago aprobado por webhook extiende la membresía; un pago de otro owner no impacta en este; la conciliación no duplica cobros.

### F7 — PostgreSQL, S3, reportes, emails

Migración a PostgreSQL con RLS, `S3Storage`, exportación PDF/Excel, emails transaccionales (invitaciones, recuperación de contraseña, avisos de vencimiento), 2FA.

---

## 14. Riesgos

| Riesgo | Mitigación |
|---|---|
| SQLite: un solo writer, sin `FOR UPDATE` ni RLS | Locking optimista con `@Version`, transacciones cortas, tests de aislamiento. PostgreSQL antes de producción real |
| Más de una instancia del backend con SQLite | No soportado: SQLite implica una sola instancia hasta la fase F7 |
| Disco: 50 MB por video × N máquinas por sede | `StorageService` con `S3Storage` antes de salir a producción |
| Dos copias del catálogo (backend y caché móvil) | Versionado con `catalog_version`; la móvil detecta cambios y recarga |
| Rutinas con ejercicios que dejan de estar disponibles | Bloquear la creación de nuevas rutinas con ese ejercicio y avisar en las existentes |
| Dos fronts con sesiones distintas | Un solo emisor de identidad: el backend. Los fronts no tienen sesiones propias |
| Deriva entre reglas de negocio documentadas e implementadas | `docs/implementacion.md` y `src/lib/server/gym.js` son la referencia durante F1 |

---

## 15. Pendientes de definición

1. **Marcador visual en el explorador** para ejercicios que no tienen máquina cargada en la sede: ¿ilustración genérica por grupo muscular, o solo mapa corporal y texto?
2. **Reconocimiento facial**: sigue fuera de alcance. Se mantienen `user_photos`, el consentimiento y el ingreso manual; el matching biométrico se definirá aparte.
3. **Modo offline del control de acceso**: fuera de alcance en esta versión.
4. **Reportes exportables**: alcance y formato se definen en F7.

---

## 16. Estado de implementación (actualizado 2026-12-18)

> Documento de continuidad. Refleja lo que **realmente** existe en el repo, no el objetivo.

### 16.1 Resumen por fase

| Fase | Estado | Detalle |
|---|---|---|
| F0 esqueleto backend | ✅ hecho | Spring Boot 4.1.3, Java 25, Maven wrapper, Flyway `V1__schema.sql`, `ddl-auto=validate`, JWT, `TenantFilter`/`TenantContext`, `CatalogSeeder` (5632 ej.), seed demo (1 owner + 1 gym + 5 roles). Test de aislamiento en `backend/src/test/java/com/opengym/tenancy/TenantIsolationTest.java` (10 casos: lectura/escritura cruzada por ruta y parámetro, owner transversal, sede ajena, rol insuficiente, desactivación inmediata). |
| F1 dominio núcleo | ✅ hecho | Auth (login/refresh rotativo/logout/lockout), usuarios+`gym_users`, planes, membresías, pagos, caja, acceso/asistencia, gastos/recurrentes/categorías, reportes, auditoría. |
| F2 backoffice BFF | ✅ hecho | Backoffice 100% API vía BFF: tokens en cookies `httpOnly` (`og_at`/`og_rt`), sesión firmada `sid`, sin SQLite. Selector de sede, `/owner` y `/admin/inventario` con upload de foto/video. |
| F3 app_movile | ❌ sin empezar | Sigue siendo el clon original SvelteKit+SQLite. Sin SPA ni Capacitor. |
| F4 inventario+media | ✅ backoffice hecho / 🔶 móvil | `GymExerciseController` + `MediaController` (5/50 MB, Range 206, borrado admin). `/admin/inventario` sube foto/video y sirve media por proxy BFF. Falta el picker en app móvil. |
| F5 trainer/rutinas | 🔶 backend ✅ / UI ❌ | Endpoints completos (ver §16.3). Faltan pantallas de trainer y `/rutina` del socio. |
| F6 MP + SaaS | 🔶 backend casi completo | Conexión cifrada AES-GCM, preferencia real, OAuth `connect-url` + `code→token` con `state` firmado y refresh automático, webhook con firma `x-signature` (HMAC-SHA256). Suscripción SaaS con job diario idempotente (`SaasBillingService`) y `POST /webhooks/saas`. **Falta**: cobro automático real contra MP (preapproval) y conciliación; pantallas OAuth en `/owner`. |
| F7 Postgres/S3/reportes/emails/2FA | ❌ | Pendiente. |

### 16.2 Backend — 15 controladores

`Auth`, `Catalog`, `Media`, `GymExercise`, `Billing`, `Attendance`, `CashShift`, `Expenses`, `Reports`, `Gym`, `GymUsers`, `Routines`, `MercadoPago`, `Saas`, `Owners`.

**Cerrado en la última iteración (2026-12-10):**
- Login por **email o username** (`AuthService.login`: si no trae `@`, matchea el local-part del email).
- **Revalidación de rol y pertenencia en cada request** contra `gym_users`/`owner_users` en `TenantFilter` (ya no confía solo en claims). Desactivar un usuario corta el acceso al instante (401→403 según token, probado 403).
- Endpoints agregados: `GET /gyms/{id}/trainers`, `POST /gyms/{id}/routines/{id}/days`, `POST /gyms/{id}/routine-days/{id}/items`, `POST /gyms/{id}/workout-sessions/{id}/sets`, `GET /gyms/{id}/socios/{id}/progress`, `POST /gyms/{id}/users/{id}/activate|deactivate`, `GET /gyms/{id}/reports/attendance`.

**Cerrado en la iteración 2026-12-18 (F6 backend):**
- MP: OAuth real (`GET /owners/{id}/mercadopago/connect-url` + `POST .../oauth/callback`, `state` HMAC con expiración), tokens cifrados con `token_expires_at` y refresh automático ante vencimiento, webhook con validación de firma `x-signature` (401 si inválida). Migración `V2__mp_oauth.sql`.
- SaaS: `SaasBillingService` (`@Scheduled`, cron `SAAS_BILLING_CRON`) factura una vez por período, marca `past_due` pasada la gracia (`SAAS_GRACE_DAYS`) y `POST /webhooks/saas` aprueba/rechaza por `provider_ref` reactivando la suscripción.

**Pendientes backend:**
- MP/SaaS: cobro automático real contra MP (preapproval/suscripción recurrente) y conciliación; el job SaaS hoy genera el pago `pending`, no debita.
- Exponer `audit_log` (se escribe pero no hay endpoint de lectura).
- Endpoints de media de socio (`face`/`profile`) cableados a `gym_users.photo_asset_id`
  (hoy el campo existe en la entidad pero ningún PATCH lo setea).
- CSRF double-submit si el backoffice pasa a usar cookies para todo.
- Botón/flujo OAuth de MP en `/owner` (hoy la UI usa conexión manual; el endpoint OAuth ya existe).
- `docs/api-backend.md` es el contrato vivo; mantenerlo sincronizado.

**Pendientes backoffice:**
- `/admin/trainers` con gestión de trainers y asignaciones (§12).
- Reportes exportables / cierre contable (F7).

### 16.3 app_backoffice — F2 cerrado

Estado: **ninguna ruta toca SQLite**. Todo pasa por el backend Spring vía BFF.

- `src/lib/server/api.js` — `backendFetch(path, {method, token, body, headers})` a `BACKEND_URL/api/v1` (JSON y `FormData`); `runWithContext`/`currentContext` (`AsyncLocalStorage`) para exponer `event`/sede a la capa de datos; `cookieValue`.
- `src/lib/server/auth.js` — `authenticate()` async → `/auth/login` + `/auth/me`; tokens en cookies `httpOnly` `og_at`/`og_rt`; sesión propia firmada con HMAC `sid` (`{u, exp}`, sliding 8h); `refreshSession()` rotativo; `apiFetch()` con refresh transparente; guards `requireUser`/`requireRole`/`requireOwner`. El browser nunca ve el JWT.
- `src/hooks.server.js` — lee `sid`, resuelve `/auth/me` y sedes (`/owners/{id}/gyms` + claims), valida la sede elegida (cookie `gymId`) y envuelve `resolve` en `runWithContext`. Rechaza el login de socios en el backoffice (usan la app móvil).
- `src/lib/server/gym.js` — capa de dominio 100% API: usuarios, planes, membresías/pagos, caja, gastos, reportes, catálogo (`getCatalogue`/`getAliases`/`getLangPacks`/`getDetails`), owner (`/owners/{id}/...`), inventario y media (`/gyms/{id}/exercises`, `/media`).
- Rutas: `admin/*`, `manager/*`, `explorador`, `/owner` (sedes + Mercado Pago + SaaS), `/admin/inventario` (alta, edición, borrado, upload foto/video).
- `src/routes/api/media/[id]/+server.js` — proxy de media con el token de la sesión (soporta `Range`).
- Eliminados: `db.js`, `schema.js`, `catalog.js`, `media.js`, `uploads.js`, rutas `exercise-media/`, `uploads/`, `/socio/*`, `/registro`, `scripts/seed-db.mjs`.
- `.env` / `.env.example` — `BACKEND_URL` + `SESSION_SECRET` (secreto HMAC de `sid`).

### 16.4 app_movile — sin tocar

Toda F3: `adapter-static` + `ssr=false`, `src/lib/api/` con refresh transparente, stores/guards, caché de catálogo en IndexedDB, `/trainer` (mis socios, inventario, editor de rutina, sesiones), `/rutina` del socio (series reps/kg/RPE), Capacitor (cámara, push, deep links).

### 16.5 Cómo correr y verificar (dev)

```powershell
# Backend (JDK 25 por env; Maven no está en PATH)
$env:JAVA_HOME='C:\Program Files\Java\jdk-25.0.5.0.2'
cd backend; .\mvnw.cmd -B -DskipTests package
java -jar target\backend-0.1.0.jar   # 8080; seeding del catálogo tarda ~30-45s
# Spec: http://localhost:8080/v3/api-docs

# Backoffice (BFF, sin SQLite). Requiere BACKEND_URL y SESSION_SECRET.
cd app_backoffice
npm run build
$env:BACKEND_URL='http://localhost:8080'; $env:SESSION_SECRET='<hex>'; node build
```

Smoke scripts (en `%TEMP%\opencode\`): `auth-smoke.ps1`, `catalog-smoke.ps1`, `media-inventory-smoke.ps1`, `billing-smoke.ps1`, `full-smoke.ps1`, `backend-gaps-smoke.ps1`, `backoffice-auth-smoke.mjs`, `bo-f2-smoke3.mjs` (E2E F2: login BFF, `/owner`, `/admin/inventario` + upload/proxy, `/payments`, catálogo).

Credenciales demo (gym 1, owner 1, password `Demo1234!`): `owner@`, `admin@`, `manager@`, `trainer@`, `socio@demo.gym`. IDs backend: owner=1, admin=2, manager=3, trainer=4, socio=5.

### 16.6 Estado git

`backend/`, `app_backoffice/`, `app_movile/` siguen **sin commit de baseline**. Último commit conocido: `ee13767`. La migración F2 quedó **sin commitear**: muchos archivos modificados en `app_backoffice/` y `backend/` (Billing/Catalog/Reports/CashShift), borrados de la capa SQLite y rutas nuevas (`owner/`, `admin/inventario/`, `api/media/`). Conviene un commit de arranque para revisar diffs.

### 16.7 Próximos pasos (en orden)

1. **Calidad**: ✅ hecho (2026-12-18). `TenantIsolationTest` (10 casos) + `.github/workflows/ci.yml` (backend `mvnw test`/`package`, backoffice `npm ci` + `npm run build`).
2. **F2**: ✅ cerrado. `gym.js`/catálogo portados a `backendFetch`; `db.js`/`schema.js`/`catalog.js`/`media.js`/`uploads.js` y rutas `exercise-media`/`uploads`/`socio`/`registro` eliminados; selector de sede + `/owner` + `/admin/inventario` con foto/video.
3. **F6**: ✅ backend (2026-12-18): firma de webhook MP + OAuth `code→token` + refresh + job SaaS + `/webhooks/saas` (`MercadoPagoSaasTest`). Pendiente: preapproval real y UI OAuth en `/owner`.
4. **F3**: convertir `app_movile` a SPA+Capacitor con cliente de API y caché de catálogo.
5. **F5 UI**: pantallas de trainer, `/rutina` del socio y `/admin/trainers` con asignaciones en el backoffice.
6. **Quick wins backend**: exponer `audit_log` + media de socio (`face`/`profile`) + PATCH de `photo_asset_id`.
7. **F7**: PostgreSQL+RLS, `S3Storage`, exports, emails, 2FA.
