#!/usr/bin/env node
// Copies personal markdown notes into Investary's notes folder (git-ignored data/notes by default), so the backend can
// index them as NOTE sources (Phase 6 / Milestone 3, docs/phase-6-milestone-3.md). The folder mirrors the source:
//
//   <source>/daily/**/*.md     daily notes            → <notes root>/daily/...
//   <source>/tickers/*.md      one file per ticker    → <notes root>/tickers/...
//   <source>/themes/*.md       one file per theme     → <notes root>/themes/...
//
// Everything else (reports/index.md, data/*.csv, hidden folders, .gitkeep, crash dumps) is not copied. Notes that are
// gone from the source are removed from the notes root. Then press "Sync notes" on the Notes page (or POST
// /api/v1/notes/sync) to update the database and the index.
//
//   node scripts/import-notes.mjs <source-folder>         shows what would change
//   node scripts/import-notes.mjs <source-folder> --yes   copies
//
// The notes root comes from INVESTARY_NOTES_ROOT (relative paths are relative to backend/), default data/notes.
// Notes are personal data: the target must never be a folder git would track.

import { copyFileSync, existsSync, mkdirSync, readFileSync, readdirSync, rmSync, statSync } from 'node:fs';
import { dirname, isAbsolute, join, relative, resolve, sep } from 'node:path';

import { fail, parseArgs, settings, trackableInRepository } from './lib/investary-data.mjs';

const FOLDERS = { daily: true, tickers: false, themes: false }; // folder → recurse into sub-folders
const MAX_FILE_BYTES = 2 * 1024 * 1024;

const args = parseArgs(process.argv.slice(2));
const sourceArg = args._[0];
if (!sourceArg) {
  fail('give the folder that holds daily/, tickers/ and themes/, e.g. node scripts/import-notes.mjs C:/notes/invest');
}
const source = resolve(sourceArg);
if (!existsSync(source) || !statSync(source).isDirectory()) {
  fail(`source folder not found: ${source}`);
}
const target = resolve(settings(args).notesRoot);
if (trackableInRepository(target)) {
  fail(`the notes folder ${target} is inside the repository and not git-ignored. Use data/notes or a folder outside the repository.`);
}
if (isInside(target, source) || isInside(source, target)) {
  fail('the source and the notes folder must not contain each other.');
}

const wanted = new Map(); // relative path (forward slashes) → absolute source path
let skipped = 0;
for (const [folder, recurse] of Object.entries(FOLDERS)) {
  for (const file of markdownFiles(join(source, folder), recurse)) {
    if (statSync(file).size > MAX_FILE_BYTES) {
      skipped++;
      continue;
    }
    wanted.set(relative(source, file).split(sep).join('/'), file);
  }
}
if (wanted.size === 0) {
  fail(`no notes found in ${source} (expected daily/, tickers/ or themes/ with .md files).`);
}

const existing = new Map();
for (const folder of Object.keys(FOLDERS)) {
  for (const file of markdownFiles(join(target, folder), true)) {
    existing.set(relative(target, file).split(sep).join('/'), file);
  }
}

const added = [...wanted.keys()].filter((path) => !existing.has(path));
const changed = [...wanted.keys()].filter((path) => existing.has(path) && !sameContent(wanted.get(path), existing.get(path)));
const removed = [...existing.keys()].filter((path) => !wanted.has(path));
const counts = Object.fromEntries(Object.keys(FOLDERS).map((folder) => [folder, [...wanted.keys()].filter((p) => p.startsWith(`${folder}/`)).length]));

console.log(`Notes in ${source}: ${counts.daily} daily, ${counts.tickers} tickers, ${counts.themes} themes`
  + (skipped ? ` (${skipped} file(s) over 2 MB skipped)` : ''));
console.log(`Notes folder ${target}: ${added.length} to add, ${changed.length} to update, ${removed.length} to remove, `
  + `${wanted.size - added.length - changed.length} unchanged.`);
if (!args.yes) {
  console.log('Nothing changed. Run again with --yes to copy.');
  process.exit(0);
}

for (const path of [...added, ...changed]) {
  const destination = join(target, ...path.split('/'));
  mkdirSync(dirname(destination), { recursive: true });
  copyFileSync(wanted.get(path), destination);
}
for (const path of removed) {
  rmSync(existing.get(path));
}
console.log('Done. Press "Sync notes" on the Notes page (or POST /api/v1/notes/sync) to index the changes.');

/** Regular .md files below `folder`, skipping hidden entries and links; none when the folder does not exist. */
function markdownFiles(folder, recurse) {
  if (!existsSync(folder)) {
    return [];
  }
  const files = [];
  for (const entry of readdirSync(folder, { withFileTypes: true })) {
    if (entry.name.startsWith('.') || entry.isSymbolicLink()) {
      continue;
    }
    const path = join(folder, entry.name);
    if (entry.isDirectory() && recurse) {
      files.push(...markdownFiles(path, recurse));
    } else if (entry.isFile() && entry.name.toLowerCase().endsWith('.md')) {
      files.push(path);
    }
  }
  return files.sort();
}

function sameContent(a, b) {
  return statSync(a).size === statSync(b).size && readFileSync(a).equals(readFileSync(b));
}

function isInside(child, parent) {
  const rel = relative(parent, child);
  return rel === '' || (!rel.startsWith('..') && !isAbsolute(rel));
}
