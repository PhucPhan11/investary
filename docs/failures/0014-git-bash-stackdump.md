# 0014 — Git Bash crash dumps (`bash.exe.stackdump`) in source folders

## What happened

`node scripts/check-harness.mjs` failed with nine `ignored-sources` problems. All were `bash.exe.stackdump` files under
`backend/src` and `frontend/src`; three more sat in the repo root, `backend/` and `frontend/`. All twelve were identical
1.4 KB files written over a few hours while agents ran shell commands in different folders.

## Cause

Git Bash runs on the MSYS2 runtime. When `bash.exe` crashes (typically while it starts, in `msys-2.0.dll`'s `fork()`
emulation, when another program such as antivirus software changes the process memory layout), it writes a stack trace
to `bash.exe.stackdump` in its current folder. The files hold only addresses, no data. `.gitignore` ignores
`*.stackdump`, so they are never committed, but the harness flags ignored files inside source folders.

## Prevention

- The Claude Code Stop hook (`.claude/settings.json`) runs `scripts/clean-stackdumps.mjs` after every turn and removes
  untracked, ignored `*.stackdump` files. Run it by hand outside Claude Code.
- If dumps keep appearing, update Git for Windows or exclude its install folder from antivirus scanning.

## Detection

- `node scripts/check-harness.mjs` reports `ignored-sources: <path>: Git Bash crash dump; remove with
  "node scripts/clean-stackdumps.mjs"`.
- `node scripts/clean-stackdumps.mjs --dry-run` lists every dump in the working tree.
