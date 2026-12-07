# Plan: 01-safety-net

| Step | What | Files |
|---|---|---|
| 1 | Tag `8556170` as `v1.0-demo` (annotated) and push the tag. | git tag only |
| 2 | Write `scripts/flow-check.sh`: the phase 4 checks as small commented functions (bash + curl + sed/grep/tr), cookie jar in a temp file, `WEB_BASE_URL` default `http://localhost:8081`, one PASS/FAIL line per check, total, exit 1 on any FAIL. Covers register (`flow_<timestamp>`, 12-char password, EU), sign in, browse, filter, game page, Premium monthly checkout with acknowledgement, Pay, Play tier-1, tier-3 upgrade message, session limit, end session, error pages, sign out. | `scripts/flow-check.sh` |
| 3 | Run it against the healthy stack (exit 0, ≥ 34 PASS) and with Catalog stopped (exit 1). | evidence only |
| 4 | Confirm D-65 to D-79 are in `DECISION_LOG.md` (no edit). Add the "Fallback" section to `docs/STATUS.md`. P-05 is already in `PROMPT_JOURNAL.md`. | `docs/STATUS.md` |
| 5 | Full `scripts/verify.sh` (now runs the flow check too), acceptance script, independent review, records, merge. | `work/`, records |
