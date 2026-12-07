# Result: 16-renewal-and-grace

**Status:** done · SPEC-R2 3.6, 7.4, 8.2; REQ-SUB-020 to 023, 026 to 028, 031; D-95, D-96; ADR-007

## What was built
- Subscription: `LifecycleJob` → `processDue(now)` (expire, renew or grace, past due; each
  subscription isolated); recovery and a simulated payment method; optimistic locking (V4) so the
  job and user actions never overwrite each other; transactional recovery (one charge per period).
- Web: grace banner on signed-in pages, `/account/payment` (Pay/Decline), the "Simulation only"
  switch.
- `scripts/demo-time-travel.sh` (demo tool; this project's MySQL only), README, ADR-007; local job
  interval 5 s (D-95).
- Flow checks: 101. Tests: 474 → 521.

## Final verify output
```
== 1/4 MySQL for the auth integration tests ==
== 2/4 Tests: compile, unit tests, integration tests, package ==
== 3/4 Build the JARs and start the whole stack ==
== 4/4 End-to-end flow check ==
TOTAL: 101 passed, 0 failed
VERIFY FULL: PASS
```
Acceptance: `TOTAL: 17 passed, 0 failed, 0 skipped`.

## For Debra
- Demo: `scripts/demo-time-travel.sh <username> renew-due`, then `grace-over` (see README).

## Known gaps
- Changes apply on the job's next run; catch-up after a long outage is one interval per run.
