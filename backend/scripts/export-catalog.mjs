// Exporta el catalogo openGym de app_movile/data/app.db a JSON para el backend.
// Uso: node backend/scripts/export-catalog.mjs [ruta-al-app.db]
import { DatabaseSync } from 'node:sqlite';
import { mkdirSync, writeFileSync } from 'node:fs';
import { dirname, join, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';

const here = dirname(fileURLToPath(import.meta.url));
const source = resolve(process.argv[2] ?? join(here, '..', '..', 'app_movile', 'data', 'app.db'));
const outDir = resolve(here, '..', 'src', 'main', 'resources', 'catalog');
mkdirSync(outDir, { recursive: true });

const db = new DatabaseSync(source, { readOnly: true });
const write = (name, rows) => {
  const file = join(outDir, name);
  writeFileSync(file, JSON.stringify(rows));
  console.log(`${name}: ${rows.length} filas`);
};

const exercises = db.prepare(`
  select id, ord, name, body_part as bodyPart, target, equipment, category, mg, sm, mk, nd, ds,
         primaries, secondaries
  from exercises order by ord`).all();

const i18n = db.prepare(`
  select exercise_id as exerciseId, lang, name, description, instructions
  from exercise_i18n where name is not null or description is not null or instructions is not null`).all();

const uiStrings = db.prepare('select lang, key, value from ui_strings').all();
const aliases = db.prepare('select drawing_id as drawingId, exercise_id as exerciseId from exercise_aliases').all();

const seededAt = db.prepare("select value from meta where key = 'seeded_at'").get()?.value ?? new Date().toISOString();
const meta = { version: seededAt, exerciseCount: exercises.length };

write('exercises.json', exercises);
write('i18n.json', i18n);
write('ui-strings.json', uiStrings);
write('aliases.json', aliases);
write('meta.json', [meta]);
console.log(`catalog version ${meta.version} (${meta.exerciseCount} ejercicios)`);
