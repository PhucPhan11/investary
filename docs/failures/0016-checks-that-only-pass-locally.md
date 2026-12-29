# 0016 — Checks that only passed on the development machine

## What happened

Preparing the first CI workflow (issue #9) showed two problems that a clean Linux checkout has and the Windows working
copy hides:

- `backend/mvnw` was committed with mode `100644`. Git Bash on Windows runs it anyway; Linux answers "Permission denied".
- `AGENTS.md` names the coverage reports in `backend/target/` and `frontend/coverage/`. The docs-drift check in
  `scripts/check-harness.mjs` wants every named path to exist, and these git-ignored folders only exist after a local build.

## Fix

- The wrapper is executable in git: `git update-index --chmod=+x backend/mvnw`.
- The docs-drift check skips the folders in `UNTRACKED_DIRS` (local data and build output).

## Prevention

- Add new scripts that Linux runs directly with `git add --chmod=+x <file>`; `core.filemode` is off on Windows, so a
  local `chmod` is not recorded.
- When agent docs name a new build output folder, add it to `UNTRACKED_DIRS`. Do not replace the list with
  `git check-ignore`: the `storage/` rule matches at any depth (see 0010) and would excuse wrong paths.

## Detection

- CI (`.github/workflows/ci.yml`) runs every check on a clean checkout for every push.
- `git ls-files -s backend/mvnw` must start with `100755`.
- Locally, run `node scripts/check-harness.mjs` in a fresh clone.
