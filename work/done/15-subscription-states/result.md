# Result: 15-subscription-states

**Status:** done · SPEC-R2 7.1–7.3, 8.2; REQ-SUB-009, 029, 030, 032; E-3, E-4; D-94

## What was built
- Subscription: statuses PENDING, ACTIVE, GRACE, PAST_DUE, CANCELED, EXPIRED; `grantsAccess` for
  ACTIVE/CANCELED before period end and GRACE for 7 days; INITIAL invoice on payment (row lock: one
  payment, one invoice); richer `/current`; `POST /current/cancel`; `GET /invoices`.
- Web: cancel confirmation ("You keep access until …"), plan status, billing history; pages use
  `hasAccess`.
- Flow checks: 93. Tests: 428 → 474.

## Final verify output
```
== 1/4 MySQL for the auth integration tests ==
== 2/4 Tests: compile, unit tests, integration tests, package ==
== 3/4 Build the JARs and start the whole stack ==
== 4/4 End-to-end flow check ==
TOTAL: 93 passed, 0 failed
VERIFY FULL: PASS
```
Acceptance: `TOTAL: 18 passed, 0 failed, 0 skipped`.

## Note
- Debra paused the run during the test step (P-07); the stopped subagent's output was checked and
  found complete (assumptions item 8).

## Known gaps
- No renewal or expiry job yet (run 16); pre-run-15 subscriptions have no invoice.
