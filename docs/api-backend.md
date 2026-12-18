# Backend openGym — contrato de API (v1)

Estado: implementado y verificado con smoke tests end-to-end.
Base: `http://localhost:8080`, prefijo `/api/v1`.
Spec vivo: `GET /v3/api-docs` (Swagger UI en `/swagger-ui.html`).

---

## 1. Autenticación

JWT HS256, access token 15 min, refresh opaco 30 días (solo se persiste su SHA-256).

| Endpoint | Método | Auth | Descripción |
|---|---|---|---|
| `/api/v1/auth/login` | POST | público | Email completo **o username** (local-part sin `@`). Bloqueo a los 5 intentos fallidos por 15 min. |
| `/api/v1/auth/refresh` | POST | público | Rota el refresh token. Reutilizar uno revocado revoca *todas* las sesiones del usuario. |
| `/api/v1/auth/logout` | POST | público | Revoca el refresh recibido. |
| `/api/v1/auth/me` | GET | Bearer | Perfil + claims `owners`/`gyms`. |
| `/api/v1/auth/gyms` | GET | público | Sedes activas para selector de registro: `{items:[{id, name, slug}]}` |
| `/api/v1/auth/register` | POST | público | Alta de socio `{gymId, email, password, firstName, lastName, dni, phone?, birthDate?, consentAccepted:true}`; 409 email/DNI repetido; queda `pending_photos` |
| `/api/v1/auth/forgot-password` | POST | público | `{email}` → 200 siempre; genera token de un uso (30 min, SHA-256 en `password_reset_tokens`). Con `app.auth.expose-reset-token=true` devuelve `resetToken` (solo dev/tests) |
| `/api/v1/auth/reset-password` | POST | público | `{token, password}`; 400 si inválido/usado/vencido; revoca sesiones del usuario |

### Clientes

- **Backoffice (BFF)**: sin header. El backend emite el refresh en cookie `og_refresh` (`HttpOnly`, `SameSite=Strict`, `Path=/api/v1/auth`, `Secure` si el request es HTTPS) y el body del login no lo incluye. El BFF (`app_backoffice`) guarda access y refresh en sus propias cookies `httpOnly` (`og_at`/`og_rt`), manda `{refreshToken}` en el body de `/auth/refresh` y nunca expone el JWT al navegador (detalle en `docs/implementacion.md` §2).
- **Móvil**: header `X-Client: mobile`. El refresh se devuelve en el body y para logout se manda en `X-Refresh-Token`.

```http
POST /api/v1/auth/login
Content-Type: application/json

{ "email": "socio@demo.gym", "password": "Demo1234!", "device": "pixel-7" }
```

```json
{
  "userId": 5,
  "email": "socio@demo.gym",
  "firstName": "Socio",
  "lastName": "Demo",
  "accessToken": "eyJ...",
  "refreshToken": "solo si X-Client: mobile"
}
```

Errores: `{"error":"invalid_credentials","message":"..."}` con 401; `locked` con 429; `invalid_request` con 400.

> CSRF está deshabilitado globalmente. La cookie de refresh se protege con `SameSite=Strict` + ruta acotada. Si el backoffice pasa a usar cookies para todo, hay que activar CSRF double-submit.

---

## 2. Tenancy y roles

- Toda ruta de negocio cuelga de `/api/v1/gyms/{gymId}/...` o `/api/v1/owners/{ownerId}/...`.
- `TenantFilter` valida el id de la ruta contra los claims del JWT:
  - `owners`: lista de owner ids del usuario (`owner_users`).
  - `gyms`: `[{ "gymId": 1, "role": "SOCIO" }]` desde `gym_users` activos.
- Si el usuario no tiene claim del gym pero **es dueño** de su owner, entra con rol `OWNER` (acceso total dentro de sus sedes). Gym ajeno o inexistente → 403.
- El rol efectivo y la pertenencia se **revalidan contra `gym_users`/`owner_users` en cada request** (§6.2), no solo con los claims del access token: desactivar a un usuario corta el acceso de inmediato (403) sin esperar el refresh.
- El `gym_id`/`owner_id` nunca se toma del body: sale del path validado (`TenantContext`).

Roles de sede: `ADMIN`, `MANAGER`, `TRAINER`, `SOCIO` (+ `OWNER` transversal).

| Operación | Quién |
|---|---|
| Crear/editar planes, membresías, pagos, gastos, caja, usuarios | ADMIN, MANAGER (+OWNER) |
| Cargar inventario y media | ADMIN, MANAGER, TRAINER (+OWNER) |
| Borrar inventario/media | solo ADMIN (+OWNER) |
| Rutinas / asignaciones / sesiones | ADMIN, MANAGER, TRAINER (+OWNER); SOCIO solo lee/registra lo propio |
| Acceso y asistencia | ADMIN, MANAGER, TRAINER (+OWNER) |
| Autoservicio propio (`/me`, `/payments`, `/attendance/members/{userId}`, `/socios/{userId}/progress`) | SOCIO solo su propio `userId`; nunca puede consultar a otro socio |

Reglas de alcance para `SOCIO` (revalidadas contra el usuario del token):
- `GET /users`, `GET /members`, `GET /attendance/occupancy|today|attempts`, `GET /trainers` y `GET /members/{userId}` ajeno → 403 (staff).
- `GET /payments` fuerza `userId = actor`; `GET /attendance/members/{userId}` y `GET /socios/{userId}/progress` solo el propio; `GET /routines` ignora `socioUserId`/filtros y devuelve solo las propias; `POST /workout-sessions/{id}/sets|finish` exige sesión propia.
- `GET /media/{id}` de una foto `face`/`profile` ajena → 403.

CORS (`CorsConfig`, `APP_CORS_ORIGINS` / `app.cors.allowed-origins`, default `*`): permite `GET/POST/PUT/PATCH/DELETE/OPTIONS`, cualquier header y expone `Content-Range`, `Accept-Ranges`, `Content-Length`. Solo bearer tokens; sin cookies cross-origin.

---

## 3. Convenciones

- Montos siempre en **centavos** (`amountCents`, `priceCents`, `openingCents`…).
- Fechas de negocio: `YYYY-MM-DD`; timestamps: ISO-8601 UTC (`2026-12-10T12:00:00Z`).
- Booleanos JSON reales; en SQLite se guardan 0/1.
- Listados: `{ "total": n, "items": [...] }` (algunos agregan `totalCents`, `approvedCents`, etc.).
- Paginación solo en catálogo (`page` 0-based, `size` máx 500).
- `version` en tablas de negocio se incrementa en cada update (optimistic locking blando).
- Auditoría: altas, pagos aprobados/anulados, check-out y cierre de caja escriben `audit_log`.

---

## 4. Catálogo global (read-only)

Sembrado al arranque desde `src/main/resources/catalog/*.json` (export del SQLite de `app_movile`). Idempotente por `catalog_meta.version`.

| Endpoint | Descripción |
|---|---|
| `GET /api/v1/catalog/version` | `{version, seededAt, exerciseCount}` |
| `GET /api/v1/catalog/exercises?lang=es&q=&bodyPart=&equipment=&category=&lite=&page=&size=` | `lite=true` devuelve los 5.632 (cache offline móvil); `lite=false` pagina y agrega descripción/instrucciones |
| `GET /api/v1/catalog/exercises/{id}?lang=` | detalle; 404 si no existe |
| `GET /api/v1/catalog/lang/{lang}` | `{lang, dict, items}`: filas i18n (`items[].instructions` ya es array) + `dict` con los textos de UI (`catalog_ui_strings`, valores parseados) |
| `GET /api/v1/catalog/aliases` | `[{drawingId, exerciseId}]` (922) |

Datos: 5.632 ejercicios, 11.264 filas i18n, 5.834 strings de UI, 922 alias.

---

## 5. Sede

| Endpoint | Método | Roles | Descripción |
|---|---|---|---|
| `/api/v1/gyms/{gymId}` | GET | cualquiera de la sede | Settings (timezone, currency, graceDays, consentVersion, address, active) |
| `/api/v1/gyms/{gymId}` | PATCH | ADMIN/MANAGER | Actualiza settings; `graceDays` 0–30 |

```json
{ "name": "Sede Central", "graceDays": 5, "currency": "ARS" }
```

---

## 6. Media (fotos y videos de la sede)

Sin transcodificación. Límites: foto 5 MB, video 50 MB. Mimes: `image/jpeg|png|webp`, `video/mp4|webm|quicktime`; `kind=invoice` acepta además `application/pdf` (máx 5 MB). Archivos bajo `STORAGE_ROOT` (default `./data/media`) en `{gymId}/…`, **cifrados en reposo AES-256-GCM** con prefijo `OGENC1` (clave `MEDIA_ENCRYPTION_KEY`; archivos legacy sin prefijo se sirven tal cual); referencia en `media_assets`. Cada lectura registra `media.access` en `audit_log`.

| Endpoint | Método | Roles | Descripción |
|---|---|---|---|
| `/api/v1/gyms/{gymId}/media?kind=photo\|video\|thumb\|face\|profile\|invoice` | POST | ADMIN/MANAGER/TRAINER | multipart `file`. Devuelve `{id, gymId, kind, mime, sizeBytes, createdAt}`. Las fotos `face`/`profile` del socio se suben por `/gyms/{gymId}/me/photos` |
| `/api/v1/gyms/{gymId}/media/{id}` | GET | cualquiera de la sede | Stream. Soporta `Range` → 206 con `Content-Range` (chunk máx 8 MB). Un `SOCIO` no puede leer una foto `face`/`profile` de otro socio → 403 |
| `/api/v1/gyms/{gymId}/media/{id}` | DELETE | ADMIN | Borra fila + archivo y desvincula referencias |

```bash
curl -X POST -H "Authorization: Bearer $TOKEN" \
  -F "kind=photo" -F "file=@maquina.jpg;type=image/jpeg" \
  http://localhost:8080/api/v1/gyms/1/media
```

Errores: 415 mime no permitido, 413 archivo grande, 404 media inexistente.

---

## 7. Inventario de ejercicios

Una fila por ejercicio *disponible* en la sede (no por máquina). `catalogExerciseId` nullable para ejercicios propios.

| Endpoint | Método | Roles | Descripción |
|---|---|---|---|
| `/api/v1/gyms/{gymId}/exercises?q=&available=` | GET | cualquiera de la sede | Lista con nombre resuelto (override → i18n → base) |
| `/api/v1/gyms/{gymId}/exercises` | POST | ADMIN/MANAGER/TRAINER | Crea; 409 si el catálogo ya está cargado en la sede |
| `/api/v1/gyms/{gymId}/exercises/{id}` | PUT | ADMIN/MANAGER/TRAINER | Update parcial (`available`, notas, media…) |
| `/api/v1/gyms/{gymId}/exercises/{id}` | DELETE | ADMIN | 409 si está en rutinas activas/borrador |

```json
{
  "catalogExerciseId": "5965",
  "machineName": "Máquina 1",
  "available": true,
  "notes": "Falta mancuerna de 30",
  "photoAssetId": 1,
  "videoAssetId": 2
}
```

Los assets deben pertenecer a la misma sede (si no, 400).

---

## 8. Planes y membresías

Regla de renovación: si la membresía vigente no venció, el nuevo mes se **apila** sobre `ends_on`; si venció, arranca hoy. Una sola membresía `active` por socio y sede.

| Endpoint | Método | Roles | Descripción |
|---|---|---|---|
| `/api/v1/gyms/{gymId}/plans?includeInactive=` | GET | sede | Lista |
| `/api/v1/gyms/{gymId}/plans` | POST | ADMIN/MANAGER | `{name, description, priceCents}` |
| `/api/v1/gyms/{gymId}/plans/{id}` | PATCH | ADMIN/MANAGER | Parcial (`active` para desactivar) |
| `/api/v1/gyms/{gymId}/members` | GET | sede | Socios con estado de membresía + `inside` |
| `/api/v1/gyms/{gymId}/members/{userId}` | GET | sede | Suscripción actual, estado y historial (24) |
| `/api/v1/gyms/{gymId}/memberships` | POST | ADMIN/MANAGER | Aplica plan y registra pago |

Estados de membresía (`members`): `none`, `active`, `expiring` (≤7 días), `grace` (vencida dentro de `grace_days` de la sede, puede entrar), `expired`.

```json
POST /api/v1/gyms/1/memberships
{ "userId": 5, "planId": 1, "method": "cash", "amountCents": 12000 }
```

Respuesta: `{membershipId, paymentId, startsOn, endsOn, wasCreated}`.
Con `method=mercadopago` + `status=pending` devuelve `{paymentId, pending:true}` y **no** toca la membresía; se activa cuando MP aprueba (webhook).

---

## 9. Pagos y anulación

| Endpoint | Método | Roles | Descripción |
|---|---|---|---|
| `/api/v1/gyms/{gymId}/payments?userId=&shiftId=&from=&to=&limit=` | GET | sede | `{total, approvedCents, items}`; cada item incluye `dni` (de `gym_users`), `shiftId`, `createdBy`, `managerFirst/managerLast` |
| `/api/v1/gyms/{gymId}/payments/{id}/void` | POST | ADMIN/MANAGER | `{reason}` obligatorio. No-ADMIN solo si el pago pertenece a un turno `open` del propio actor; fuera de turno o turno cerrado → 403 (solo ADMIN) |

Anular un pago aprobado:
- si el pago había creado la membresía → membresía pasa a `voided`;
- si era renovación → `ends_on` vuelve al valor anterior (`membership_prev_ends`);
- el pago queda `voided` con `voided_at/voided_by/void_reason`.

---

## 10. Acceso y asistencia

`POST /api/v1/gyms/{gymId}/access/scan` — ADMIN/MANAGER/TRAINER
```json
{ "userId": 5, "method": "manual" }   //  o { "dni": "30444555" }
```
Permite si hay membresía vigente o dentro de la gracia; registra en `access_attempts` (`allowed|denied|unknown`) y abre visita si corresponde. Devuelve `{allowed, result, message, daysLeft, membership}`.

| Endpoint | Descripción |
|---|---|
| `POST /api/v1/gyms/{gymId}/attendance/{id}/check-out` | Cierra visita (`method` opcional) |
| `GET /api/v1/gyms/{gymId}/attendance/occupancy` | `{inside, people[]}` |
| `GET /api/v1/gyms/{gymId}/attendance/today?limit=` | Visitas de hoy |
| `GET /api/v1/gyms/{gymId}/attendance/members/{userId}?from=&to=&limit=` | Historial del socio |
| `GET /api/v1/gyms/{gymId}/access/attempts?limit=` | Últimos intentos con resultado |

Un solo check-in abierto por socio: si ya está adentro, el scan no duplica la visita.

---

## 11. Caja

| Endpoint | Método | Roles | Descripción |
|---|---|---|---|
| `/api/v1/gyms/{gymId}/cash-shifts/current` | GET | ADMIN/MANAGER | `{open:false}` o turno con `cashInCents`/`expectedCents` |
| `/api/v1/gyms/{gymId}/cash-shifts/open` | POST | ADMIN/MANAGER | `{openingCents}`; 409 si ya hay una abierta |
| `/api/v1/gyms/{gymId}/cash-shifts/{id}/close` | POST | ADMIN/MANAGER | `{countedCents, notes}` → expected = apertura + pagos `cash` aprobados del turno; devuelve `differenceCents` |
| `/api/v1/gyms/{gymId}/cash-shifts` | GET | ADMIN/MANAGER | Lista turnos `?status=open\|closed&limit=` (`items` con manager, montos, diferencia, notas) |
| `/api/v1/gyms/{gymId}/cash-shifts/{id}` | GET | ADMIN/MANAGER | Detalle del turno |
| `/api/v1/gyms/{gymId}/cash-shifts/{id}/correct` | POST | ADMIN | Corrige turno `closed` `{countedCents?, reason}`; motivo obligatorio; recalcula diferencia, agrega nota y audita `cash.correct` |

---

## 12. Gastos

| Endpoint | Método | Roles | Descripción |
|---|---|---|---|
| `/api/v1/gyms/{gymId}/expense-categories` | GET/POST | ADMIN/MANAGER (POST) | Categorías; nombre único por sede (409) |
| `/api/v1/gyms/{gymId}/expenses?from=&to=&limit=` | GET/POST | ADMIN/MANAGER (POST) | `{categoryId, description, amountCents>0, supplier, method, expenseDate, invoiceAssetId}` |
| `/api/v1/gyms/{gymId}/expenses/recurring` | GET/POST | ADMIN/MANAGER (POST) | `{description, amountCents, dayOfMonth 1–28, …}` |
| `/api/v1/gyms/{gymId}/expenses/recurring/generate` | POST | ADMIN/MANAGER | Genera el gasto del mes en curso una sola vez por recurrente |
| `/api/v1/gyms/{gymId}/expenses/recurring/pending` | GET | ADMIN/MANAGER | Recurrentes activos aún no cargados este mes: `{month, dayOfMonth, items}` (aviso HU-25) |

---

## 13. Reportes

| Endpoint | Descripción |
|---|---|
| `GET /api/v1/gyms/{gymId}/reports/income?from=&to=` | Total aprobado + desglose por método |
| `GET /api/v1/gyms/{gymId}/reports/expenses?from=&to=` | Total + desglose por categoría |
| `GET /api/v1/gyms/{gymId}/reports/dashboard` | Socios, membresías activas/por vencer/vencidas, adentro ahora, ingresos día/mes, gastos mes, caja abierta, últimos 10 pagos; extras `newThisMonth`, `todayVisitsCount`, `yesterdayVisits`, `byPlan`, `last7`, `peakHour` |
| `GET /api/v1/gyms/{gymId}/reports/attendance?from=&to=` | Visitas totales, adentro ahora, desglose por día y por método |
| `GET /api/v1/gyms/{gymId}/reports/export?report=income\|expenses\|attendance&format=csv\|pdf&from=&to=` | ADMIN/MANAGER. Descarga CSV (`text/csv`) o PDF (`application/pdf`) con `Content-Disposition: attachment`, respetando el rango |
| `GET /api/v1/gyms/{gymId}/audit?action=&entity=&limit=` | ADMIN. Lectura de `audit_log` de la sede (`id, userId, userName, action, entity, entityId, detail, at`) |

`from`/`to` aceptan `YYYY-MM-DD` o ISO completo; default = mes en curso.

---

## 14. Users de la sede

| Endpoint | Método | Roles | Descripción |
|---|---|---|---|
| `/api/v1/gyms/{gymId}/users?role=&q=&active=` | GET | sede | Lista con rol y estado |
| `/api/v1/gyms/{gymId}/users` | POST | ADMIN/MANAGER | Crea usuario global + vínculo. Roles permitidos: `SOCIO`, `TRAINER`, `MANAGER`. Password mínimo 8. 409 si email/DNI ya está en la sede |
| `/api/v1/gyms/{gymId}/users/{userId}` | PATCH | ADMIN/MANAGER/TRAINER | Edita datos, `status`, `active`, `dni` |
| `/api/v1/gyms/{gymId}/users/{userId}/activate` | POST | ADMIN/MANAGER | Reactiva el vínculo en la sede (efecto inmediato) |
| `/api/v1/gyms/{gymId}/users/{userId}/deactivate` | POST | ADMIN/MANAGER | Desactiva el vínculo; el acceso a la sede pasa a 403 al instante |

Si el email ya existe como usuario global, se reutiliza la identidad y solo se agrega el vínculo a la sede (multi-gym).

### 14.1 Autoservicio del socio (`/me`)

Cualquier usuario con fila en `gym_users` de la sede opera **solo sus propios datos**; si no pertenece a la sede → 404. Cada mutación audita (`profile.update`, `medical.update`, `photos.upload`, `photos.delete`, `consent.withdraw`).

| Endpoint | Método | Descripción |
|---|---|---|
| `/api/v1/gyms/{gymId}/me` | GET | `{userId, email, firstName, lastName, phone, birthDate, createdAt, role, dni, active, status, consentAt, consentVersion, photoAssetId, medicalConditions, medications, allergies, medicalNotes, medicalUpdatedAt}` |
| `/api/v1/gyms/{gymId}/me` | PATCH | Parcial `{firstName, lastName, phone, email, birthDate}`; email único → 409 |
| `/api/v1/gyms/{gymId}/me/medical` | GET | `{medicalConditions, medications, allergies, medicalNotes, medicalUpdatedAt}` |
| `/api/v1/gyms/{gymId}/me/medical` | PUT | Reemplaza los 4 campos clínicos (trim, máx 2000 c/u, vacío → null) y actualiza `medicalUpdatedAt` |
| `/api/v1/gyms/{gymId}/me/photos` | GET | `{items:[{id, kind, mime, sizeBytes, createdAt, url}], faceCount, maxFacePhotos:5, profilePhotoId}` |
| `/api/v1/gyms/{gymId}/me/photos?kind=face\|profile` | POST | multipart `file`. `face`: máx 5 (400 si se supera), setea `consentAt`/`consentVersion` y pasa `pending_photos` → `active`. `profile`: reemplaza `gym_users.photo_asset_id` y borra la foto anterior. Devuelve `{id, gymId, kind, mime, sizeBytes, createdAt, faceCount}` |
| `/api/v1/gyms/{gymId}/me/photos/{id}` | DELETE | Solo fotos propias `face`/`profile`; devuelve `{ok, id}` |
| `/api/v1/gyms/{gymId}/me/consent/withdraw` | POST | Borra todas las fotos `face` propias, limpia consentimiento y vuelve a `pending_photos`; devuelve `{ok, removed, consentAt:null, status}` |

```json
POST /api/v1/gyms/1/me/photos?kind=face
Content-Type: multipart/form-data  (file=@rostro.jpg)

{ "id": 12, "gymId": 1, "kind": "face", "mime": "image/jpeg", "sizeBytes": 84213, "createdAt": "2026-12-18T12:00:00Z", "faceCount": 1 }
```

---

## 15. Trainers y rutinas

| Endpoint | Método | Roles | Descripción |
|---|---|---|---|
| `/api/v1/gyms/{gymId}/trainers` | GET | sede | Lista trainers de la sede |
| `/api/v1/gyms/{gymId}/trainer-assignments?trainerUserId=&active=` | GET | sede | Asignaciones trainer→socio |
| `/api/v1/gyms/{gymId}/trainer-assignments` | POST | ADMIN/MANAGER/TRAINER | `{trainerUserId, socioUserId, active}`; valida roles en la sede |
| `/api/v1/gyms/{gymId}/routines?socioUserId=&status=` | GET | sede | SOCIO ve solo las suyas |
| `/api/v1/gyms/{gymId}/routines/{id}` | GET | sede | Rutina con días e ítems (nombre resuelto del inventario) |
| `/api/v1/gyms/{gymId}/routines` | POST | ADMIN/MANAGER/TRAINER | Crea rutina + días + ítems en una transacción |
| `/api/v1/gyms/{gymId}/routines/{id}` | PUT | ADMIN/MANAGER/TRAINER | Update parcial; si viene `days`, reemplaza días/ítems |
| `/api/v1/gyms/{gymId}/routines/{id}/days` | POST | ADMIN/MANAGER/TRAINER | Agrega un día `{label, focus?, position?}` → `{dayId, position}` |
| `/api/v1/gyms/{gymId}/routine-days/{dayId}/items` | POST | ADMIN/MANAGER/TRAINER | Agrega ítem al día; valida ejercicio disponible de la sede → `{itemId, position}` |
| `/api/v1/gyms/{gymId}/socios/{userId}/progress` | GET | sede | Sesiones, series, series hechas y volumen (kg·reps) del socio; SOCIO solo el suyo |
| `/api/v1/gyms/{gymId}/workout-sessions` | POST | SOCIO (propias) / staff | `{routineDayId?, notes?}` |
| `/api/v1/gyms/{gymId}/workout-sessions/{id}/sets` | POST | SOCIO (propias) / staff | `{routineItemId?, setNumber, reps?, weightKg?, rpe?, done?}` → `{setId}` |
| `/api/v1/gyms/{gymId}/workout-sessions/{id}/finish` | POST | SOCIO (propias) / staff | `{notes?}` |

```json
POST /api/v1/gyms/1/routines
{
  "socioUserId": 6,
  "name": "Full body 3x",
  "goal": "Fuerza",
  "status": "draft",
  "days": [
    { "label": "Día 1", "focus": "Piernas",
      "items": [{ "gymExerciseId": 1, "sets": 3, "reps": "10", "restSeconds": 90 }] }
  ]
}
```

Los ítems deben apuntar a ejercicios `available=1` de la misma sede. `status`: `draft|active|archived`.

---

## 16. Owner y SaaS

| Endpoint | Método | Roles | Descripción |
|---|---|---|---|
| `/api/v1/owners/{ownerId}/gyms` | GET | OWNER | Sedes con socios, membresías activas y gente adentro |
| `/api/v1/owners/{ownerId}/gyms` | POST | OWNER | `{name, slug, timezone?, currency?, graceDays?, address?}`; slug único por owner (409) |
| `/api/v1/owners/{ownerId}/summary` | GET | OWNER | Consolidado: sedes, socios, ingresos/gastos del mes |
| `/api/v1/saas/plans` | GET | autenticado | Planes SaaS activos |
| `/api/v1/owners/{ownerId}/subscription` | GET/PUT | OWNER | Suscripción SaaS (separada de los cobros del gym) |
| `/api/v1/owners/{ownerId}/saas-payments` | GET | OWNER | Historial de pagos SaaS |
| `/api/v1/webhooks/saas` | POST | público | `{providerRef, status, ownerId?}` → aprueba/rechaza pago SaaS por `provider_ref` (idempotente); aprobar reactiva `past_due` |

Job de facturación SaaS (`SaasBillingService`, cron `SAAS_BILLING_CRON`, default 06:00):
por cada suscripción `active`/`past_due` con `next_billing_at <= hoy` crea un
`saas_payments` `pending` por el precio del plan (una vez por período) y avanza
`next_billing_at` un mes; si la mora supera `SAAS_GRACE_DAYS` (5) la suscripción pasa a
`past_due`. El cobro automático real contra Mercado Pago (preapproval) sigue pendiente.

---

## 17. Mercado Pago (por owner)

Tokens OAuth guardados **cifrados** (AES-GCM, clave `MP_ENC_KEY`).

| Endpoint | Método | Descripción |
|---|---|---|
| `/api/v1/owners/{ownerId}/mercadopago` | GET | `{connected, mpUserId, liveMode, connectedAt, updatedAt, tokenExpiresAt}` |
| `/api/v1/owners/{ownerId}/mercadopago/connect-url` | GET | URL de autorización OAuth de MP + `state` firmado (HMAC, expira en 10 min) |
| `/api/v1/owners/{ownerId}/mercadopago/oauth/callback` | POST | `{code, state}` → canjea `code` por access + refresh token (cifrados) |
| `/api/v1/owners/{ownerId}/mercadopago` | PUT | Carga manual (fallback): `{accessToken, refreshToken?, mpUserId?, liveMode?}` |
| `/api/v1/owners/{ownerId}/mercadopago` | DELETE | Desconecta |
| `/api/v1/owners/{ownerId}/payments/{paymentId}/mercadopago/preference` | POST | Crea preferencia real contra la API de MP para un pago `pending`; devuelve `{preferenceId, initPoint}` |
| `/api/v1/webhooks/mercadopago` | POST | Público. `{type, externalReference, status, paymentId}` + headers `x-signature` / `x-request-id` |

Flujo de cobro por MP:
1. `POST /memberships` con `method=mercadopago`, `status=pending` → pago pendiente, membresía intacta.
2. `POST .../preference` → link de pago (`init_point`) y `provider_ref` guardado (usa el access token vigente).
3. Webhook con `externalReference = paymentId` y `status=approved|rejected` → pago aprobado/rechazado; si aprueba, se crea/renueva la membresía con la misma regla de apilado y se vincula `membership_id`.

OAuth y tokens (`MercadoPagoService`):
- `connect-url` arma `{oauth-base}?client_id=…&response_type=code&platform_id=mp&state=…&redirect_uri=…`.
- El `state` es `ownerId:userId:exp:hmac` y se valida en el callback (owner, firma y expiración).
- `POST {api-base}/oauth/token` (`grant_type=authorization_code`) devuelve `access_token`, `refresh_token`, `user_id`, `expires_in`, `live_mode`; se guardan cifrados y con `token_expires_at`.
- Al usar el token, si vence en ≤5 min se refresca solo con `grant_type=refresh_token`.
- Firma del webhook: header `x-signature: ts=…,v1=…`; `v1` = HMAC-SHA256 del secreto `MP_WEBHOOK_SECRET` sobre `id:<externalReference>;request-id:<x-request-id>;ts:<ts>;`. Firma inválida → 401. Sin `MP_WEBHOOK_SECRET` configurado se acepta sin verificar (solo dev) y se loguea warning.

---

## 18. Configuración

`application.yml` (todo con env override):

| Clave | Default | Nota |
|---|---|---|
| `DATABASE_PATH` | `./data/app.db` | SQLite; `PRAGMA foreign_keys=ON` |
| `JWT_SECRET` | secreto de dev | **cambiar en producción** (≥32 bytes) |
| `STORAGE_ROOT` | `./data/media` | archivos de media (cifrados AES-GCM) |
| `MEDIA_ENCRYPTION_KEY` (`app.media.encryption-key`) | clave de dev | clave para cifrar media en reposo; rotarla invalida archivos cifrados previos |
| `MP_ENC_KEY` | clave de dev | cifra tokens MP; rotarla invalida los guardados |
| `MP_CLIENT_ID` / `MP_CLIENT_SECRET` | vacío | credenciales de la app MP para OAuth |
| `MP_REDIRECT_URI` | `http://localhost:5173/owner/mp/callback` | redirect URI del OAuth |
| `MP_OAUTH_BASE` | `https://auth.mercadopago.com.ar/authorization` | URL de autorización OAuth |
| `MP_WEBHOOK_SECRET` | vacío | secreto de firma `x-signature`; vacío = sin verificar (dev) |
| `BACKOFFICE_URL` | `http://localhost:5173` | back_urls de MP |
| `MP_API_BASE` | `https://api.mercadopago.com` | override para tests |
| `SAAS_BILLING_CRON` | `0 0 6 * * *` | cron del job de facturación SaaS (`-` lo desactiva) |
| `SAAS_GRACE_DAYS` | `5` | días de mora antes de `past_due` |
| `app.demo.seed` | `true` | sembrar owner/gym/usuarios demo |
| `app.demo.password` | `Demo1234!` | password de los demo |
| `app.catalog.seed-on-start` | `true` | carga idempotente del catálogo |
| `APP_CORS_ORIGINS` (`app.cors.allowed-origins`) | `*` | orígenes permitidos para la app móvil/backoffice en dev; lista separada por comas o `*` |

Usuarios demo (gym 1, owner 1): `owner@`, `admin@`, `manager@`, `trainer@`, `socio@demo.gym`.

---

## 19. Correr y verificar

Maven no está en el PATH; el JDK 25 debe exportarse por shell:

```powershell
$env:JAVA_HOME='C:\Program Files\Java\jdk-25.0.5.0.2'
.\mvnw.cmd -B -DskipTests package
java -jar target\backend-0.1.0.jar
# spec: http://localhost:8080/v3/api-docs
```

`ddl-auto: validate` está siempre activo: si una entidad no calza con `V1__schema.sql`, el arranque falla a propósito.

Exportar catálogo desde el SQLite de `app_movile`:

```bash
node scripts/export-catalog.mjs [ruta/app.db]
```

### Smoke tests ejecutados

- Auth: login cookie vs móvil, refresh con rotación, reuse → revoca todo (401), bloqueo 5 intentos → 429, logout revoca cookie (401 después).
- Catálogo: 5.632 ejercicios, búsqueda `sentadilla` = 431, detalle + 404, aliases 922.
- Media: upload trainer OK, mime inválido 415, Range `bytes=0-9` → 206/10 bytes, gym ajeno 403.
- Inventario: alta, duplicado 409, update `available=false`, socio 403, trainer delete 403, admin delete 200.
- Membresías: aplicar, renovar apila mes, estado `active`, anular pago revierte, pending MP no activa.
- Acceso: scan permitido con gracia, occupancy 1 → 0 tras checkout.
- Caja: abrir, expected, cerrar con diferencia.
- Gastos: categoría, gasto, recurrente generado 1 vez (segunda = 0).
- Reportes: income/dashboard consistentes con pagos y gastos.
- Rutinas: trainer crea con ítem del inventario, socio ajeno 403, activar, sesión iniciar/finish.
- Owner: sus sedes, crear sede, 409 slug duplicado, settings PATCH, sede ajena 403.
- SaaS: planes, suscripción, vencimiento próximo.
- MP: conectar cifrado, status, webhook ignorado para referencia desconocida.

---

## 20. Pendientes conocidos

> Estado consolidado por fase: `docs/plan-saas.md` §16.2 y §16.7.

1. ~~Webhook MP sin firma / OAuth `code → token`~~: resuelto (2026-12-18). Firma `x-signature`, OAuth con `state` firmado y refresh automático del access token; ver `MercadoPagoSaasTest`.
2. ~~Facturación SaaS sin job ni webhook~~: resuelto (`SaasBillingService` + `/webhooks/saas`). Falta cobro automático real contra MP (preapproval/subscriptions) y conciliación de estados.
3. Acceso facial: **fuera de alcance v1.0**; solo se registra el método del intento, sin matching biométrico. El ingreso es manual.
4. Migración a PostgreSQL + RLS (fase siguiente); el SQL está escrito para ser portable salvo detalles de SQLite.
5. Reportes: exportables CSV/PDF implementados (`/reports/export`); falta XLSX, serie temporal dedicada y cierre contable mensual.
6. Refresh cookie: si el backoffice usa cookies para todo, activar CSRF double-submit.
7. ~~`audit_log`: sin endpoint de lectura~~: resuelto (`GET /gyms/{gymId}/audit`, solo ADMIN).
8. `backend/src/test/`: `TenantIsolationTest` (10), `MercadoPagoSaasTest` (5), `F3SocioApiTest` (8) y `F8FeaturesApiTest` (7) — 30/30 verdes. CI incluye backend (tests + package), backoffice (build) y app_movile (build).
9. Faltantes de HU tras F8 (detalle en `docs/implementacion.md` §15): cerradas HU-01/15/24/26/28 y agregados recuperación de contraseña, corrección de caja, exportables, cifrado de media y log de accesos. Quedan: SMTP/emails transaccionales (HU-04/09/12/13/18/25), preapproval Mercado Pago (HU-10), 2FA (HU-29), invitación de managers (HU-18), aviso automático al admin por diferencia de caja (HU-14), XLSX y filtro arbitrario del dashboard (HU-20/23). HU-05 (reconocimiento facial) está fuera de alcance v1.0.
10. ~~Brechas front↔API de F5/F6/F3~~: resueltas en F8 (`/admin/trainers`, OAuth MP en `/owner` + callback, checkout MP en `/socio/pagos`, upload de factura en `/admin/gastos`, `/admin/caja`).
