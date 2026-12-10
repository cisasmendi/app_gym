// Single source of truth for the SQLite schema. The seed script and any future
// migration tooling import this, so the shape used at runtime and the shape written
// at build time can never drift apart.
export const SCHEMA = `
CREATE TABLE IF NOT EXISTS meta (
  key   TEXT PRIMARY KEY,
  value TEXT
);

-- ---------------------------------------------------------------------------
-- openGym catalogue (kept from the original explorer)
-- ---------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS exercises (
  id         TEXT PRIMARY KEY,
  ord        INTEGER NOT NULL DEFAULT 0,
  name       TEXT NOT NULL,
  body_part  TEXT,
  target     TEXT,
  equipment  TEXT,
  category   TEXT,
  mg         TEXT,
  sm         TEXT,
  img        TEXT,
  gif        TEXT,
  fv         TEXT,
  mv         TEXT,
  hd         INTEGER NOT NULL DEFAULT 0,
  mk         TEXT,
  nd         TEXT,
  ds         INTEGER,
  primaries  TEXT,
  secondaries TEXT
);

CREATE INDEX IF NOT EXISTS idx_exercises_body_part ON exercises(body_part);
CREATE INDEX IF NOT EXISTS idx_exercises_target    ON exercises(target);
CREATE INDEX IF NOT EXISTS idx_exercises_equipment ON exercises(equipment);
CREATE INDEX IF NOT EXISTS idx_exercises_category  ON exercises(category);

CREATE TABLE IF NOT EXISTS exercise_aliases (
  drawing_id  TEXT PRIMARY KEY,
  exercise_id TEXT NOT NULL REFERENCES exercises(id) ON DELETE CASCADE
);

CREATE TABLE IF NOT EXISTS exercise_i18n (
  exercise_id  TEXT NOT NULL REFERENCES exercises(id) ON DELETE CASCADE,
  lang         TEXT NOT NULL,
  name         TEXT,
  description  TEXT,
  instructions TEXT,
  PRIMARY KEY (exercise_id, lang)
);

CREATE INDEX IF NOT EXISTS idx_exercise_i18n_lang ON exercise_i18n(lang);

CREATE TABLE IF NOT EXISTS ui_strings (
  lang  TEXT NOT NULL,
  key   TEXT NOT NULL,
  value TEXT NOT NULL,
  PRIMARY KEY (lang, key)
);

-- ---------------------------------------------------------------------------
-- Gym management
-- ---------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS users (
  id              INTEGER PRIMARY KEY AUTOINCREMENT,
  username        TEXT NOT NULL UNIQUE,
  email           TEXT UNIQUE,
  password_hash   TEXT NOT NULL,
  role            TEXT NOT NULL CHECK (role IN ('admin', 'manager', 'socio')),
  first_name      TEXT,
  last_name       TEXT,
  dni             TEXT UNIQUE,
  birth_date      TEXT,
  phone           TEXT,
  photo_path      TEXT,
  status          TEXT NOT NULL DEFAULT 'active', -- active | pending_photos | inactive
  active          INTEGER NOT NULL DEFAULT 1,
  failed_attempts INTEGER NOT NULL DEFAULT 0,
  locked_until    TEXT,
  consent_at      TEXT,
  consent_version TEXT,
  medical_conditions TEXT,
  medications        TEXT,
  allergies          TEXT,
  medical_notes      TEXT,
  medical_updated_at TEXT,
  created_at      TEXT NOT NULL,
  last_login_at   TEXT
);

CREATE INDEX IF NOT EXISTS idx_users_role ON users(role);

CREATE TABLE IF NOT EXISTS sessions (
  id           TEXT PRIMARY KEY,
  user_id      INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  created_at   TEXT NOT NULL,
  last_seen_at TEXT NOT NULL,
  expires_at   TEXT NOT NULL,
  ip           TEXT,
  user_agent   TEXT
);

CREATE INDEX IF NOT EXISTS idx_sessions_user ON sessions(user_id);

CREATE TABLE IF NOT EXISTS settings (
  key   TEXT PRIMARY KEY,
  value TEXT NOT NULL
);

CREATE TABLE IF NOT EXISTS plans (
  id          INTEGER PRIMARY KEY AUTOINCREMENT,
  name        TEXT NOT NULL,
  description TEXT,
  price_cents INTEGER NOT NULL,
  active      INTEGER NOT NULL DEFAULT 1,
  created_at  TEXT NOT NULL
);

CREATE TABLE IF NOT EXISTS memberships (
  id         INTEGER PRIMARY KEY AUTOINCREMENT,
  user_id    INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  plan_id    INTEGER NOT NULL REFERENCES plans(id),
  starts_on  TEXT NOT NULL,
  ends_on    TEXT NOT NULL,
  status     TEXT NOT NULL DEFAULT 'active', -- active | cancelled | voided
  created_at TEXT NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_memberships_user ON memberships(user_id);
CREATE INDEX IF NOT EXISTS idx_memberships_ends ON memberships(ends_on);

CREATE TABLE IF NOT EXISTS cash_shifts (
  id               INTEGER PRIMARY KEY AUTOINCREMENT,
  manager_id       INTEGER NOT NULL REFERENCES users(id),
  opened_at        TEXT NOT NULL,
  closed_at        TEXT,
  opening_cents    INTEGER NOT NULL DEFAULT 0,
  counted_cents    INTEGER,
  expected_cents   INTEGER,
  difference_cents INTEGER,
  status           TEXT NOT NULL DEFAULT 'open', -- open | closed
  notes            TEXT
);

CREATE INDEX IF NOT EXISTS idx_shifts_manager ON cash_shifts(manager_id, status);

CREATE TABLE IF NOT EXISTS payments (
  id                   INTEGER PRIMARY KEY AUTOINCREMENT,
  user_id              INTEGER NOT NULL REFERENCES users(id),
  membership_id        INTEGER REFERENCES memberships(id),
  plan_id              INTEGER REFERENCES plans(id),
  amount_cents         INTEGER NOT NULL,
  method               TEXT NOT NULL, -- cash | card | transfer | other | mercadopago
  status               TEXT NOT NULL, -- approved | pending | rejected | voided
  provider             TEXT,
  provider_ref         TEXT,
  shift_id             INTEGER REFERENCES cash_shifts(id),
  created_by           INTEGER REFERENCES users(id),
  created_at           TEXT NOT NULL,
  voided_at            TEXT,
  voided_by            INTEGER REFERENCES users(id),
  void_reason          TEXT,
  membership_prev_ends TEXT,
  membership_was_created INTEGER NOT NULL DEFAULT 0
);

CREATE INDEX IF NOT EXISTS idx_payments_user    ON payments(user_id);
CREATE INDEX IF NOT EXISTS idx_payments_created ON payments(created_at);

CREATE TABLE IF NOT EXISTS attendance (
  id            INTEGER PRIMARY KEY AUTOINCREMENT,
  user_id       INTEGER NOT NULL REFERENCES users(id),
  check_in_at   TEXT NOT NULL,
  check_out_at  TEXT,
  method_in     TEXT NOT NULL DEFAULT 'manual',
  method_out    TEXT,
  authorized_by INTEGER REFERENCES users(id),
  created_at    TEXT NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_attendance_user ON attendance(user_id);
CREATE INDEX IF NOT EXISTS idx_attendance_in   ON attendance(check_in_at);

CREATE TABLE IF NOT EXISTS access_attempts (
  id            INTEGER PRIMARY KEY AUTOINCREMENT,
  user_id       INTEGER REFERENCES users(id),
  at            TEXT NOT NULL,
  method        TEXT NOT NULL,
  result        TEXT NOT NULL, -- allowed | denied | unknown
  message       TEXT,
  authorized_by INTEGER REFERENCES users(id)
);

CREATE TABLE IF NOT EXISTS expense_categories (
  id     INTEGER PRIMARY KEY AUTOINCREMENT,
  name   TEXT NOT NULL UNIQUE,
  active INTEGER NOT NULL DEFAULT 1
);

CREATE TABLE IF NOT EXISTS expenses (
  id           INTEGER PRIMARY KEY AUTOINCREMENT,
  category_id  INTEGER REFERENCES expense_categories(id),
  description  TEXT NOT NULL,
  amount_cents INTEGER NOT NULL,
  supplier     TEXT,
  method       TEXT,
  expense_date TEXT NOT NULL,
  invoice_path TEXT,
  recurring_id INTEGER REFERENCES recurring_expenses(id),
  created_by   INTEGER REFERENCES users(id),
  created_at   TEXT NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_expenses_date ON expenses(expense_date);

CREATE TABLE IF NOT EXISTS recurring_expenses (
  id           INTEGER PRIMARY KEY AUTOINCREMENT,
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

CREATE TABLE IF NOT EXISTS user_photos (
  id         INTEGER PRIMARY KEY AUTOINCREMENT,
  user_id    INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  kind       TEXT NOT NULL, -- face | profile
  path       TEXT NOT NULL,
  created_at TEXT NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_user_photos_user ON user_photos(user_id);

CREATE TABLE IF NOT EXISTS audit_log (
  id        INTEGER PRIMARY KEY AUTOINCREMENT,
  user_id   INTEGER REFERENCES users(id),
  action    TEXT NOT NULL,
  entity    TEXT,
  entity_id TEXT,
  detail    TEXT,
  at        TEXT NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_audit_at ON audit_log(at);
`

// Columns added after the first release. `migrate` applies them to an existing
// database without touching its data; fresh databases already get them from SCHEMA.
export const COLUMN_MIGRATIONS = [
  ['users', 'medical_conditions', 'ALTER TABLE users ADD COLUMN medical_conditions TEXT'],
  ['users', 'medications', 'ALTER TABLE users ADD COLUMN medications TEXT'],
  ['users', 'allergies', 'ALTER TABLE users ADD COLUMN allergies TEXT'],
  ['users', 'medical_notes', 'ALTER TABLE users ADD COLUMN medical_notes TEXT'],
  ['users', 'medical_updated_at', 'ALTER TABLE users ADD COLUMN medical_updated_at TEXT'],
]

export function migrate (db) {
  for (const [table, column, ddl] of COLUMN_MIGRATIONS) {
    const columns = db.prepare(`PRAGMA table_info(${table})`).all().map(row => row.name)
    if (!columns.includes(column)) db.exec(ddl)
  }
}
