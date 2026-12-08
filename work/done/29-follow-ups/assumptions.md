# Assumptions: 29-follow-ups

- **A-1 (review finding 1):** `GAMEFLIX_JOBS_ENABLED=true` is in `.env.example` (Debra's request,
  and run 28's rule that every Compose variable is there), but `scripts/make-env.sh` does not write
  it to `.env`: `scripts/with-env.sh` exports all of `.env` to the Maven tests, and an environment
  variable outranks `gameflix.jobs.enabled=false` in the test properties, so the account-deletion
  job would run during the auth tests. Compose's `${GAMEFLIX_JOBS_ENABLED:-true}` gives the
  default; `.env.example` and RUNBOOK say to remove the key from `.env` before `scripts/verify.sh`.
  This run's `make-env.sh` check was changed to match (it contradicted the corrected spec). D-112.
- **A-2 (earlier runs' acceptance scripts):** three checks of earlier runs contradicted this run's
  spec or had a baseline that moved, and were changed, with a comment naming A-2:
  run 27 AC-5 now reads only the `## Results` table (D-111 puts the new numbers in a second table
  beside the old ones); run 28 AC-2 compares `docs/SPEC.md` with commit `0d61745` (main before
  run 28) instead of `main`, which failed as soon as run 28 was merged; run 28 AC-4 accepts at
  least 28 backlog rows.
