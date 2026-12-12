#!/usr/bin/env node
// Removes Git Bash (MSYS2) crash dumps (`bash.exe.stackdump` and other `*.stackdump` files) from the working tree.
// Run by the Claude Code Stop hook (.claude/settings.json); safe to run by hand. No dependencies.
//
//   node scripts/clean-stackdumps.mjs            remove them
//   node scripts/clean-stackdumps.mjs --dry-run  only list them
//
// Only untracked, git-ignored files are touched (git lists them, so node_modules is never walked). The script
// always exits 0 so it can never fail a Claude turn. See docs/failures/0014-git-bash-stackdump.md.

import { execFileSync } from 'node:child_process';
import { rmSync } from 'node:fs';
import { dirname, join, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';

const ROOT = resolve(dirname(fileURLToPath(import.meta.url)), '..');
const dryRun = process.argv.includes('--dry-run');

try {
  const files = execFileSync('git', ['ls-files', '-z', '--others', '--ignored', '--exclude-standard', '--', '*.stackdump'],
    { cwd: ROOT, encoding: 'utf8' }).split('\0').filter((file) => file.endsWith('.stackdump'));
  let removed = 0;
  for (const file of files) {
    if (dryRun) {
      console.log(file);
      continue;
    }
    try {
      rmSync(join(ROOT, file), { force: true });
      removed++;
    } catch (error) {
      console.error(`clean-stackdumps: could not remove ${file}: ${error.message}`);
    }
  }
  if (dryRun && files.length > 0) {
    console.log(`${files.length} stackdump file(s) would be removed`);
  } else if (removed > 0) {
    console.log(`Removed ${removed} stackdump file(s)`);
  }
} catch (error) {
  console.error(`clean-stackdumps: ${error.message}`);
}
process.exitCode = 0;
