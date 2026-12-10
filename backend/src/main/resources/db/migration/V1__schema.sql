-- openGym backend - esquema inicial (SQLite)
-- Montos en centavos, fechas ISO-8601 en UTC, booleanos como INTEGER 0/1.

CREATE TABLE saas_plans (
  id          INTEGER PRIMARY KEY AUTOINCREMENT,
  name        TEXT NOT NULL,
  price_cents INTEGER NOT NULL,
  interval    TEXT NOT NULL DEFAULT 'monthly',
  features    TEXT,
  active      INTEGER NOT NULL DEFAULT 1,
  created_at  TEXT NOT NULL
);

CREATE TABLE owners (
  id           INTEGER PRIMARY KEY AUTOINCREMENT,
  name         TEXT NOT NULL,
  slug         TEXT NOT NULL UNIQUE,
  status       TEXT NOT NULL DEFAULT 'active',
  saas_plan_id INTEGER REFERENCES saas_plans(id),
  created_at   TEXT NOT NULL
);

CREATE TABLE gyms (
  id              INTEGER PRIMARY KEY AUTOINCREMENT,
  owner_id        INTEGER NOT NULL REFERENCES owners(id) ON DELETE CASCADE,
  name            TEXT NOT NULL,
  slug            TEXT NOT NULL,
  timezone        TEXT NOT NULL DEFAULT 'America/Argentina/Buenos_Aires',
  currency        TEXT NOT NULL DEFAULT 'ARS',
  grace_days      INTEGER NOT NULL DEFAULT 3,
  consent_version TEXT,
  address         TEXT,
  active          INTEGER NOT NULL DEFAULT 1,
  created_at      TEXT NOT NULL,
  UNIQUE (owner_id, slug)
);

CREATE INDEX idx_gyms_owner ON gyms(owner_id);

CREATE TABLE users (
  id              INTEGER PRIMARY KEY AUTOINCREMENT,
  email           TEXT NOT NULL UNIQUE,
  password_hash   TEXT NOT NULL,
  first_name      TEXT,
  last_name       TEXT,
  phone           TEXT,
  birth_date      TEXT,
  status          TEXT NOT NULL DEFAULT 'active',
  failed_attempts INTEGER NOT NULL DEFAULT 0,
  locked_until    TEXT,
  created_at      TEXT NOT NULL,
  last_login_at   TEXT
);

CREATE TABLE media_assets (
  id           INTEGER PRIMARY KEY AUTOINCREMENT,
  gym_id       INTEGER NOT NULL REFERENCES gyms(id) ON DELETE CASCADE,
  kind         TEXT NOT NULL CHECK (kind IN ('photo', 'video', 'thumb', 'face', 'profile', 'invoice')),
  storage_key  TEXT NOT NULL,
  mime         TEXT NOT NULL,
  size_bytes   INTEGER NOT NULL,
  created_by   INTEGER REFERENCES users(id),
  created_at   TEXT NOT NULL
);

CREATE INDEX idx_media_gym ON media_assets(gym_id, kind);

CREATE TABLE gym_users (
  id                  INTEGER PRIMARY KEY AUTOINCREMENT,
  gym_id              INTEGER NOT NULL REFERENCES gyms(id) ON DELETE CASCADE,
  user_id             INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  role                TEXT NOT NULL CHECK (role IN ('ADMIN', 'MANAGER', 'TRAINER', 'SOCIO')),
  dni                 TEXT,
  status              TEXT NOT NULL DEFAULT 'active',
  active              INTEGER NOT NULL DEFAULT 1,
  consent_at          TEXT,
  consent_version     TEXT,
  photo_asset_id      INTEGER REFERENCES media_assets(id),
  medical_conditions  TEXT,
  medications         TEXT,
  allergies           TEXT,
  medical_notes       TEXT,
  medical_updated_at  TEXT,
  created_at          TEXT NOT NULL,
  version             INTEGER NOT NULL DEFAULT 0,
  UNIQUE (gym_id, user_id),
  UNIQUE (gym_id, dni)
);

CREATE INDEX idx_gym_users_gym_role ON gym_users(gym_id, role);
CREATE INDEX idx_gym_users_user ON gym_users(user_id);

CREATE TABLE owner_users (
  owner_id   INTEGER NOT NULL REFERENCES owners(id) ON DELETE CASCADE,
  user_id    INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  role       TEXT NOT NULL DEFAULT 'OWNER',
  created_at TEXT NOT NULL,
  PRIMARY KEY (owner_id, user_id)
);

CREATE TABLE refresh_tokens (
  id         INTEGER PRIMARY KEY AUTOINCREMENT,
  user_id    INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  token_hash TEXT NOT NULL UNIQUE,
  expires_at TEXT NOT NULL,
  revoked_at TEXT,
  device     TEXT,
  created_at TEXT NOT NULL
);

CREATE INDEX idx_refresh_tokens_user ON refresh_tokens(user_id);

CREATE TABLE audit_log (
  id        INTEGER PRIMARY KEY AUTOINCREMENT,
  gym_id    INTEGER REFERENCES gyms(id),
  owner_id  INTEGER REFERENCES owners(id),
  user_id   INTEGER REFERENCES users(id),
  action    TEXT NOT NULL,
  entity    TEXT,
  entity_id TEXT,
  detail    TEXT,
  at        TEXT NOT NULL
);

CREATE INDEX idx_audit_gym_at ON audit_log(gym_id, at);
CREATE INDEX idx_audit_owner_at ON audit_log(owner_id, at);

CREATE TABLE plans (
  id          INTEGER PRIMARY KEY AUTOINCREMENT,
  gym_id      INTEGER NOT NULL REFERENCES gyms(id) ON DELETE CASCADE,
  name        TEXT NOT NULL,
  description TEXT,
  price_cents INTEGER NOT NULL,
  active      INTEGER NOT NULL DEFAULT 1,
  created_at  TEXT NOT NULL,
  version     INTEGER NOT NULL DEFAULT 0
);

CREATE INDEX idx_plans_gym ON plans(gym_id, active);

CREATE TABLE memberships (
  id         INTEGER PRIMARY KEY AUTOINCREMENT,
  gym_id     INTEGER NOT NULL REFERENCES gyms(id) ON DELETE CASCADE,
  user_id    INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  plan_id    INTEGER NOT NULL REFERENCES plans(id),
  starts_on  TEXT NOT NULL,
  ends_on    TEXT NOT NULL,
  status     TEXT NOT NULL DEFAULT 'active' CHECK (status IN ('active', 'cancelled', 'voided')),
  created_at TEXT NOT NULL,
  version    INTEGER NOT NULL DEFAULT 0
);

CREATE INDEX idx_memberships_gym_user ON memberships(gym_id, user_id);
CREATE INDEX idx_memberships_gym_ends ON memberships(gym_id, ends_on);

CREATE TABLE cash_shifts (
  id               INTEGER PRIMARY KEY AUTOINCREMENT,
  gym_id           INTEGER NOT NULL REFERENCES gyms(id) ON DELETE CASCADE,
  manager_id       INTEGER NOT NULL REFERENCES users(id),
  opened_at        TEXT NOT NULL,
  closed_at        TEXT,
  opening_cents    INTEGER NOT NULL DEFAULT 0,
  counted_cents    INTEGER,
  expected_cents   INTEGER,
  difference_cents INTEGER,
  status           TEXT NOT NULL DEFAULT 'open' CHECK (status IN ('open', 'closed')),
  notes            TEXT,
  version          INTEGER NOT NULL DEFAULT 0
);

CREATE INDEX idx_cash_shifts_gym_status ON cash_shifts(gym_id, status);
CREATE INDEX idx_cash_shifts_manager ON cash_shifts(manager_id, status);

CREATE TABLE payments (
  id                     INTEGER PRIMARY KEY AUTOINCREMENT,
  gym_id                 INTEGER NOT NULL REFERENCES gyms(id) ON DELETE CASCADE,
  user_id                INTEGER NOT NULL REFERENCES users(id),
  membership_id          INTEGER REFERENCES memberships(id),
  plan_id                INTEGER REFERENCES plans(id),
  amount_cents           INTEGER NOT NULL,
  method                 TEXT NOT NULL CHECK (method IN ('cash', 'card', 'transfer', 'other', 'mercadopago')),
  status                 TEXT NOT NULL CHECK (status IN ('approved', 'pending', 'rejected', 'voided')),
  provider               TEXT,
  provider_ref           TEXT,
  shift_id               INTEGER REFERENCES cash_shifts(id),
  created_by             INTEGER REFERENCES users(id),
  created_at             TEXT NOT NULL,
  voided_at              TEXT,
  voided_by              INTEGER REFERENCES users(id),
  void_reason            TEXT,
  membership_prev_ends   TEXT,
  membership_was_created INTEGER NOT NULL DEFAULT 0,
  version                INTEGER NOT NULL DEFAULT 0
);

CREATE INDEX idx_payments_gym_created ON payments(gym_id, created_at);
CREATE INDEX idx_payments_gym_user ON payments(gym_id, user_id);
CREATE UNIQUE INDEX idx_payments_provider_ref ON payments(provider, provider_ref) WHERE provider_ref IS NOT NULL;

CREATE TABLE attendance (
  id            INTEGER PRIMARY KEY AUTOINCREMENT,
  gym_id        INTEGER NOT NULL REFERENCES gyms(id) ON DELETE CASCADE,
  user_id       INTEGER NOT NULL REFERENCES users(id),
  check_in_at   TEXT NOT NULL,
  check_out_at  TEXT,
  method_in     TEXT NOT NULL DEFAULT 'manual' CHECK (method_in IN ('facial', 'manual')),
  method_out    TEXT CHECK (method_out IN ('facial', 'manual')),
  authorized_by INTEGER REFERENCES users(id),
  created_at    TEXT NOT NULL
);

CREATE INDEX idx_attendance_gym_user ON attendance(gym_id, user_id);
CREATE INDEX idx_attendance_gym_in ON attendance(gym_id, check_in_at);

CREATE TABLE access_attempts (
  id            INTEGER PRIMARY KEY AUTOINCREMENT,
  gym_id        INTEGER NOT NULL REFERENCES gyms(id) ON DELETE CASCADE,
  user_id       INTEGER REFERENCES users(id),
  at            TEXT NOT NULL,
  method        TEXT NOT NULL,
  result        TEXT NOT NULL CHECK (result IN ('allowed', 'denied', 'unknown')),
  message       TEXT,
  authorized_by INTEGER REFERENCES users(id)
);

CREATE INDEX idx_access_attempts_gym_at ON access_attempts(gym_id, at);

CREATE TABLE expense_categories (
  id     INTEGER PRIMARY KEY AUTOINCREMENT,
  gym_id INTEGER NOT NULL REFERENCES gyms(id) ON DELETE CASCADE,
  name   TEXT NOT NULL,
  active INTEGER NOT NULL DEFAULT 1,
  UNIQUE (gym_id, name)
);

CREATE TABLE recurring_expenses (
  id           INTEGER PRIMARY KEY AUTOINCREMENT,
  gym_id       INTEGER NOT NULL REFERENCES gyms(id) ON DELETE CASCADE,
  category_id  INTEGER REFERENCES expense_categories(id),
  description  TEXT NOT NULL,
  amount_cents INTEGER NOT NULL,
  supplier     TEXT,
  method       TEXT,
  day_of_month INTEGER NOT NULL DEFAULT 1,
  active       INTEGER NOT NULL DEFAULT 1,
  created_by   INTEGER REFERENCES users(id),
  created_at   TEXT NOT NULL
);

CREATE INDEX idx_recurring_expenses_gym ON recurring_expenses(gym_id, active);

CREATE TABLE expenses (
  id              INTEGER PRIMARY KEY AUTOINCREMENT,
  gym_id          INTEGER NOT NULL REFERENCES gyms(id) ON DELETE CASCADE,
  category_id     INTEGER REFERENCES expense_categories(id),
  description     TEXT NOT NULL,
  amount_cents    INTEGER NOT NULL,
  supplier        TEXT,
  method          TEXT,
  expense_date    TEXT NOT NULL,
  invoice_asset_id INTEGER REFERENCES media_assets(id),
  recurring_id    INTEGER REFERENCES recurring_expenses(id),
  created_by      INTEGER REFERENCES users(id),
  created_at      TEXT NOT NULL,
  version         INTEGER NOT NULL DEFAULT 0
);

CREATE INDEX idx_expenses_gym_date ON expenses(gym_id, expense_date);

-- Catalogo openGym: global, read-only para la API.
CREATE TABLE catalog_exercises (
  id          TEXT PRIMARY KEY,
  ord         INTEGER NOT NULL DEFAULT 0,
  name        TEXT NOT NULL,
  body_part   TEXT,
  target      TEXT,
  equipment   TEXT,
  category    TEXT,
  mg          TEXT,
  sm          TEXT,
  mk          TEXT,
  nd          TEXT,
  ds          INTEGER,
  primaries   TEXT,
  secondaries TEXT
);

CREATE INDEX idx_catalog_body_part ON catalog_exercises(body_part);
CREATE INDEX idx_catalog_target ON catalog_exercises(target);
CREATE INDEX idx_catalog_equipment ON catalog_exercises(equipment);
CREATE INDEX idx_catalog_category ON catalog_exercises(category);
CREATE INDEX idx_catalog_name ON catalog_exercises(name);

CREATE TABLE catalog_exercise_i18n (
  exercise_id  TEXT NOT NULL REFERENCES catalog_exercises(id) ON DELETE CASCADE,
  lang         TEXT NOT NULL,
  name         TEXT,
  description  TEXT,
  instructions TEXT,
  PRIMARY KEY (exercise_id, lang)
);

CREATE INDEX idx_catalog_i18n_lang ON catalog_exercise_i18n(lang);

CREATE TABLE catalog_ui_strings (
  lang  TEXT NOT NULL,
  key   TEXT NOT NULL,
  value TEXT NOT NULL,
  PRIMARY KEY (lang, key)
);

CREATE TABLE catalog_aliases (
  drawing_id  TEXT PRIMARY KEY,
  exercise_id TEXT NOT NULL REFERENCES catalog_exercises(id) ON DELETE CASCADE
);

CREATE TABLE catalog_meta (
  id             INTEGER PRIMARY KEY CHECK (id = 1),
  version        TEXT NOT NULL,
  seeded_at      TEXT NOT NULL,
  exercise_count INTEGER NOT NULL DEFAULT 0
);

-- Inventario de ejercicios disponibles en cada sede.
CREATE TABLE gym_exercises (
  id                  INTEGER PRIMARY KEY AUTOINCREMENT,
  gym_id              INTEGER NOT NULL REFERENCES gyms(id) ON DELETE CASCADE,
  catalog_exercise_id TEXT REFERENCES catalog_exercises(id),
  name_override       TEXT,
  machine_name        TEXT,
  available           INTEGER NOT NULL DEFAULT 1,
  notes               TEXT,
  photo_asset_id      INTEGER REFERENCES media_assets(id),
  video_asset_id      INTEGER REFERENCES media_assets(id),
  thumb_asset_id      INTEGER REFERENCES media_assets(id),
  created_by          INTEGER REFERENCES users(id),
  created_at          TEXT NOT NULL,
  updated_at          TEXT,
  version             INTEGER NOT NULL DEFAULT 0,
  UNIQUE (gym_id, catalog_exercise_id)
);

CREATE INDEX idx_gym_exercises_gym_available ON gym_exercises(gym_id, available);

CREATE TABLE trainer_assignments (
  id              INTEGER PRIMARY KEY AUTOINCREMENT,
  gym_id          INTEGER NOT NULL REFERENCES gyms(id) ON DELETE CASCADE,
  trainer_user_id INTEGER NOT NULL REFERENCES users(id),
  socio_user_id   INTEGER NOT NULL REFERENCES users(id),
  active          INTEGER NOT NULL DEFAULT 1,
  since           TEXT NOT NULL,
  UNIQUE (gym_id, trainer_user_id, socio_user_id)
);

CREATE INDEX idx_trainer_assignments_trainer ON trainer_assignments(gym_id, trainer_user_id, active);
CREATE INDEX idx_trainer_assignments_socio ON trainer_assignments(gym_id, socio_user_id, active);

CREATE TABLE routines (
  id              INTEGER PRIMARY KEY AUTOINCREMENT,
  gym_id          INTEGER NOT NULL REFERENCES gyms(id) ON DELETE CASCADE,
  socio_user_id   INTEGER NOT NULL REFERENCES users(id),
  trainer_user_id INTEGER REFERENCES users(id),
  name            TEXT NOT NULL,
  goal            TEXT,
  notes           TEXT,
  status          TEXT NOT NULL DEFAULT 'draft' CHECK (status IN ('draft', 'active', 'archived')),
  valid_from      TEXT,
  valid_until     TEXT,
  created_at      TEXT NOT NULL,
  updated_at      TEXT,
  version         INTEGER NOT NULL DEFAULT 0
);

CREATE INDEX idx_routines_gym_socio ON routines(gym_id, socio_user_id, status);

CREATE TABLE routine_days (
  id         INTEGER PRIMARY KEY AUTOINCREMENT,
  routine_id INTEGER NOT NULL REFERENCES routines(id) ON DELETE CASCADE,
  position   INTEGER NOT NULL DEFAULT 0,
  label      TEXT NOT NULL,
  focus      TEXT
);

CREATE INDEX idx_routine_days_routine ON routine_days(routine_id, position);

CREATE TABLE routine_items (
  id              INTEGER PRIMARY KEY AUTOINCREMENT,
  routine_day_id  INTEGER NOT NULL REFERENCES routine_days(id) ON DELETE CASCADE,
  position        INTEGER NOT NULL DEFAULT 0,
  gym_exercise_id INTEGER NOT NULL REFERENCES gym_exercises(id),
  sets            INTEGER,
  reps            TEXT,
  rest_seconds    INTEGER,
  load_note       TEXT,
  tempo           TEXT,
  rpe             TEXT,
  notes           TEXT
);

CREATE INDEX idx_routine_items_day ON routine_items(routine_day_id, position);

CREATE TABLE workout_sessions (
  id             INTEGER PRIMARY KEY AUTOINCREMENT,
  gym_id         INTEGER NOT NULL REFERENCES gyms(id) ON DELETE CASCADE,
  socio_user_id  INTEGER NOT NULL REFERENCES users(id),
  routine_day_id INTEGER REFERENCES routine_days(id),
  started_at     TEXT NOT NULL,
  finished_at    TEXT,
  notes          TEXT
);

CREATE INDEX idx_workout_sessions_socio ON workout_sessions(gym_id, socio_user_id, started_at);

CREATE TABLE workout_sets (
  id                INTEGER PRIMARY KEY AUTOINCREMENT,
  session_id        INTEGER NOT NULL REFERENCES workout_sessions(id) ON DELETE CASCADE,
  routine_item_id   INTEGER REFERENCES routine_items(id),
  set_number        INTEGER NOT NULL,
  reps              INTEGER,
  weight_kg         REAL,
  rpe               REAL,
  done              INTEGER NOT NULL DEFAULT 0
);

CREATE INDEX idx_workout_sets_session ON workout_sets(session_id, set_number);

CREATE TABLE mp_connections (
  id                 INTEGER PRIMARY KEY AUTOINCREMENT,
  owner_id           INTEGER NOT NULL UNIQUE REFERENCES owners(id) ON DELETE CASCADE,
  mp_user_id         TEXT,
  access_token_enc   TEXT NOT NULL,
  refresh_token_enc  TEXT,
  live_mode          INTEGER NOT NULL DEFAULT 0,
  connected_at       TEXT NOT NULL,
  updated_at         TEXT
);

CREATE TABLE owner_subscriptions (
  id                 INTEGER PRIMARY KEY AUTOINCREMENT,
  owner_id           INTEGER NOT NULL UNIQUE REFERENCES owners(id) ON DELETE CASCADE,
  saas_plan_id       INTEGER NOT NULL REFERENCES saas_plans(id),
  status             TEXT NOT NULL DEFAULT 'active',
  mp_subscription_id TEXT,
  next_billing_at    TEXT,
  created_at         TEXT NOT NULL,
  updated_at         TEXT
);

CREATE TABLE saas_payments (
  id           INTEGER PRIMARY KEY AUTOINCREMENT,
  owner_id     INTEGER NOT NULL REFERENCES owners(id) ON DELETE CASCADE,
  amount_cents INTEGER NOT NULL,
  status       TEXT NOT NULL,
  provider_ref TEXT,
  created_at   TEXT NOT NULL
);

CREATE INDEX idx_saas_payments_owner ON saas_payments(owner_id, created_at);
