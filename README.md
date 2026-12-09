# openGym muscle explorer — Svelte SPA

Standalone proof of concept: the openGym body map and muscle-filtered exercise explorer,
extracted from `frontend/src` and rebuilt with Svelte 5 + Vite. No backend, no account, no sync.

## Run

```bash
npm install
npm run dev
```

Open http://localhost:5173. Add `?m=chest` (or any muscle id) to open on that muscle.
The UI starts in Spanish; the ES/EN selector in the header switches without a reload and
remembers the choice in `localStorage` (`nuevo_pagina.lang`).

```bash
npm run build      # production build in dist/
npm run preview    # serve the build
npm run sync       # copy the module again from ../frontend
npm run parity     # diff local logic against the original frontend
```

## What is copied

`scripts/sync-openGym.mjs` copies these files from `../frontend/src`:

- `lib/body-paths.js` (SVG geometry, MuscleMap / MIT)
- `lib/body-geometry.js`, `lib/body-geometry-level.js`
- `lib/muscles.js` (only the import block is rewritten)
- `lib/muscle-filter.js`
- `lib/exercises.js`, `lib/exercises-data.js`, `lib/exercise-muscle-map.json`
- `lib/i18n-core.js`, `lib/exercise-aliases.js`, `lib/catalogue-langs.js`
- `lib/catalogue-v13-ids.json`
- `locales/es.js`, `exercise-names/es.js`, `instr/es.js` (Spanish UI, names and steps)
- `instr/en.js`, `exercise-desc/en.js` (English fallback and detail chunks)

`src/lib/openGym/details/desc-es.js` is generated once from `desc-en.js` by
`npm run translate:desc` (Google Translate endpoint, cached). It is not copied by `sync`; re-run
the translation script after the English descriptions change.

`lib/openGym/compat.js` holds the small helpers `muscles.js` needs (`isWarmupRow`, `todayISO`,
`weekKey`, `workoutAt`, `queueOf`) so the whole workout/history modules are not pulled in.
Keep it in step with the originals.

## UI

- `BodyMap.svelte`: front/back SVG, clickable muscles, keyboard and screen-reader labels.
- `MuscleExplorer.svelte`: groups, muscles with catalogue counts, AND/OR, search, body part
  and equipment filters, paging.
- `ExerciseRow.svelte`: thumbnail + primary/also-trains line.
- `ExerciseDetail.svelte`: image, tags, muscle stimulus percentages, lazy description/steps.
- `lib/openGym/i18n.js`: Svelte adapter over `i18n-core.js` with `setLang`, `langChange` and
  `detailsVersion` stores. Exercise names, instructions and descriptions are Spanish; the
  description pack is machine-translated.

## Media

The Vite dev/preview server maps `/exercise-media/*` to `../catalogue/media/*`, so no media is
copied. A production deployment must serve that folder or set `VITE_IMG_BASE` / `VITE_GIF_BASE`.

## Note

This directory is a prototype. `exercises-data.js` is ~1.2 MB and the detail packs are loaded
on demand (~2.4 MB). Do not edit the synced files by hand: change the frontend source and run
`npm run sync`.
