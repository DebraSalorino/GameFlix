# Result: 01-safety-net

**Status:** done · **Branch:** run/01-safety-net · **Pre-run main:** 8556170

## What was built
- Tag `v1.0-demo` (annotated, 98aba9c) on commit `8556170`, pushed to origin.
- `scripts/flow-check.sh`: the phase 4 checks as 12 small commented functions (bash, curl,
  sed/grep/tr/awk), 46 PASS/FAIL lines and a total; exit 1 on any failure. `scripts/verify.sh`
  now runs it as step 4/4. Game and plan ids are looked up by name, not hard-coded.
- `docs/STATUS.md`: a Fallback section (`git checkout v1.0-demo`, `scripts/demo-reset.sh`).
- D-65 to D-79 confirmed present and unchanged; P-05 already in `PROMPT_JOURNAL.md`.

## Final verify output (after the review fixes)
```
== 1/4 MySQL for the auth integration tests ==
== 2/4 Tests: compile, unit tests, integration tests, package ==
== 3/4 Build the JARs and start the whole stack ==
== 4/4 End-to-end flow check ==
TOTAL: 46 passed, 0 failed
VERIFY FULL: PASS
```
Tests: 54 (unchanged). Acceptance: `TOTAL: 8 passed, 0 failed, 2 skipped` (AC-3 is covered by the flow check itself, AC-6 by verify).

## Known gaps
- Each run registers one new account (`flow_<timestamp>`); the database keeps them until
  `scripts/demo-reset.sh`. Run 08 (rate limiting: 3 registrations per address per hour) will
  need its limit raised for the flow check (`RATE_LIMIT_REGISTER_PER_IP`).
- No walkthrough: this run adds no request path to the application.

## Other ideas (not built)
- A `--keep-going` / `--only <check>` option for debugging single checks.
