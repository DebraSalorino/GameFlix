# Safety net

## Goal
Protect the graded release 1 demo before anything changes, and give every later run a
re-runnable end-to-end check. Record the release 2 decisions.

## Who it is for
Debra, who must still be able to demo release 1 on Dec 8, and every later run.

## Behavior
- The commit that `main` points to before this run is tagged `v1.0-demo` and the tag is pushed.
  `git checkout v1.0-demo && scripts/demo-reset.sh` gives the working release 1 stack.
- `scripts/flow-check.sh` repeats the phase 4 curl checks in `docs/evidence/phase-4.txt`
  against the running stack at http://localhost:8081 with a cookie jar: register
  `flow_<timestamp>` with a 12-character password and region EU, sign in, browse, filter, open a
  game, choose Premium monthly, tick the acknowledgement, Pay, Play a tier-1 game ("Now
  playing"), try a tier-3 game (the upgrade message), end the session, sign out. It prints one
  PASS or FAIL line per check and a total.
- Failure case: with `catalog-service` stopped, the script reports FAIL lines and exits 1.
- `docs/STATUS.md` gains a "Fallback" section with the two commands above.
- `DECISION_LOG.md` already contains D-65 to D-79 when this run starts. Confirm they are
  there; do not rewrite them. If they are missing, copy the rows from `docs/SPEC-R2.md`
  section 14 exactly.
- `PROMPT_JOURNAL.md` records the kickoff prompt.

## Out of scope
Any change to application code, tests, Compose or CI.

## Constraints
The script uses only `bash` and `curl`, takes the base URL from `WEB_BASE_URL` (default
http://localhost:8081), and leaves the stack running. Each check is a small function with a
comment. Later runs add checks to it and never remove one.

## Depends on
Nothing.

## Done when
1. `git ls-remote --tags origin v1.0-demo` prints the tag, and it points to the pre-run commit.
2. `scripts/flow-check.sh` exits 0 against a healthy stack and prints at least 34 PASS lines.
3. `docker compose stop catalog-service && scripts/flow-check.sh` exits non-zero (then start
   it again).
4. `scripts/verify.sh` (full) passes, with the same 54 tests as before.
5. `grep -c '^| D-7[0-9]' DECISION_LOG.md` is 10 and D-65 to D-69 are present.
6. `docs/STATUS.md` has the Fallback section.
