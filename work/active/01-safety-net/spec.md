# Spec: 01-safety-net

Pre-run commit on `main`: `8556170`. Every criterion traces to `idea.md` (section in brackets).

| # | Acceptance criterion | Traces to |
|---|---|---|
| AC-1 | The tag `v1.0-demo` exists on `origin` and points to commit `8556170` (the commit `main` pointed to before this run). | Behavior 1; Done when 1 |
| AC-2 | `scripts/flow-check.sh` exists, is executable, uses only `bash` and `curl` (plus standard text tools), reads its base URL from `WEB_BASE_URL` (default `http://localhost:8081`), and leaves the stack running. | Behavior 2; Constraints |
| AC-3 | Against a healthy stack it registers `flow_<timestamp>` with a 12-character password and region EU, signs in, browses, filters, opens a game, chooses Premium monthly, ticks the acknowledgement, pays, plays a tier-1 game ("Now playing"), tries a tier-3 game (upgrade message), ends the session and signs out. | Behavior 2 |
| AC-4 | It prints one `PASS` or `FAIL` line per check and a total line, has at least 34 checks, and exits 0 when all pass. Each check is a small function with a comment. | Behavior 2; Done when 2; Constraints |
| AC-5 | With `catalog-service` stopped it prints `FAIL` lines and exits non-zero. | Failure case; Done when 3 |
| AC-6 | `scripts/verify.sh` (full) passes, with the same 54 tests as before (no test added or removed). | Done when 4 |
| AC-7 | `DECISION_LOG.md` has D-65 to D-79 unchanged: `grep -c '^\| D-7[0-9]'` is 10 and D-65 to D-69 are present. | Behavior 4; Done when 5 |
| AC-8 | `docs/STATUS.md` has a "Fallback" section with `git checkout v1.0-demo` and `scripts/demo-reset.sh`. | Behavior 3; Done when 6 |
| AC-9 | `PROMPT_JOURNAL.md` records the kickoff prompt (P-05). | Behavior 5 |
| AC-10 | No application code, test, Compose or CI file changes. | Out of scope |
