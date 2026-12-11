#!/usr/bin/env node
// Keeps the committed graphify code map (graphify-out/) in step with the code. Run by the Claude Code Stop hook
// (.claude/settings.json); safe to run by hand. No dependencies.
//
//   node scripts/refresh-code-map.mjs           refresh in the background if code changed since the last refresh
//   node scripts/refresh-code-map.mjs --wait    the same, in the foreground (prints graphify's output)
//   node scripts/refresh-code-map.mjs --force   refresh in the foreground even if nothing changed
//
// "Changed" means HEAD, the uncommitted diff or the untracked files under CODE_PATHS differ from the last
// successful refresh. Only the code graph is rebuilt (`graphify update .`, no model); doc concepts still need
// `/graphify . --update`. The script always exits 0 so it can never fail a Claude turn; problems go to stderr
// and to graphify-out/.graphify_hook.log (git-ignored, like all graphify-out/.graphify_* state).

import { createHash } from 'node:crypto';
import { execFileSync, execSync, spawn } from 'node:child_process';
import { closeSync, existsSync, openSync, readFileSync, rmSync, statSync, writeFileSync } from 'node:fs';
import { dirname, join, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';

const ROOT = resolve(dirname(fileURLToPath(import.meta.url)), '..');
const OUT = join(ROOT, 'graphify-out');
const STATE_FILE = join(OUT, '.graphify_hook_state');
const LOCK_FILE = join(OUT, '.graphify_hook.lock');
const LOG_FILE = join(OUT, '.graphify_hook.log');
const CODE_PATHS = ['backend/src', 'frontend/src', 'scripts'];
const STALE_LOCK_MS = 15 * 60 * 1000;
const GRAPHIFY_TIMEOUT_MS = 10 * 60 * 1000;

const args = new Set(process.argv.slice(2));

try {
  main();
} catch (error) {
  warn(error.message);
}
process.exitCode = 0;

function main() {
  if (!existsSync(OUT)) {
    return; // no code map in this checkout
  }
  const force = args.has('--force');
  const fingerprint = codeFingerprint();
  const worker = args.has('--worker'); // started below, after the lock was taken for it
  if (!force && readState() === fingerprint) {
    if (worker) {
      rmSync(LOCK_FILE, { force: true });
    }
    return;
  }
  if (!worker && lockHeld()) {
    return; // a refresh is already running; the next turn checks again
  }
  writeFileSync(LOCK_FILE, `${process.pid} ${new Date().toISOString()}\n`);
  if (worker || args.has('--wait') || force) {
    refresh(fingerprint);
  } else {
    // graphify takes about a minute even with nothing to rebuild, so the hook must not wait for it.
    const log = openSync(LOG_FILE, 'w');
    const child = spawn(process.execPath, [fileURLToPath(import.meta.url), '--worker'],
      { cwd: ROOT, detached: true, stdio: ['ignore', log, log], windowsHide: true });
    child.unref();
    closeSync(log);
  }
}

function refresh(fingerprint) {
  try {
    // A fixed command line through the shell, so PATH shims (graphify.exe, graphify.cmd) resolve on Windows too.
    execSync('graphify update .', { cwd: ROOT, stdio: 'inherit', timeout: GRAPHIFY_TIMEOUT_MS, windowsHide: true });
    // Record what was mapped; edits made while graphify ran are picked up by the next run.
    writeFileSync(STATE_FILE, fingerprint + '\n');
    console.log(`[refresh-code-map] code map refreshed ${new Date().toISOString()}`);
  } catch (error) {
    const reason = error.status === 9009 || error.status === 127
      ? 'graphify is not on PATH (pip install graphifyy)'
      : `graphify update failed (${error.status ?? error.code ?? error.message})`;
    warn(reason);
  } finally {
    rmSync(LOCK_FILE, { force: true });
  }
}

function codeFingerprint() {
  const git = (...gitArgs) => execFileSync('git', gitArgs, { cwd: ROOT, encoding: 'utf8', maxBuffer: 256 * 1024 * 1024 });
  return createHash('sha256')
    .update(git('rev-parse', 'HEAD'))
    .update('\0')
    .update(git('diff', 'HEAD', '--', ...CODE_PATHS))
    .update('\0')
    .update(git('ls-files', '--others', '--exclude-standard', '--', ...CODE_PATHS))
    .digest('hex');
}

function readState() {
  return existsSync(STATE_FILE) ? readFileSync(STATE_FILE, 'utf8').trim() : '';
}

function lockHeld() {
  if (!existsSync(LOCK_FILE)) {
    return false;
  }
  if (Date.now() - statSync(LOCK_FILE).mtimeMs > STALE_LOCK_MS) {
    rmSync(LOCK_FILE, { force: true });
    return false;
  }
  return true;
}

function warn(message) {
  console.error(`[refresh-code-map] code map not refreshed: ${message}; run "graphify update ." by hand.`);
}
