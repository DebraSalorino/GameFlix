# ADR-007: Scheduled jobs and simulated renewals

**Status:** Proposed by Claude Code, pending Debra's review (D-65 reverses D-08 and D-45; SPEC-R2
sections 3.6 and 7.4); built by run 16 · **Date:** 2026-12-07

## Context
Release 1 had no background work (D-08): a subscription simply stopped being current when its
period ended, and nothing ever set EXPIRED (D-45). Release 2 asks for renewals, a 7-day grace
period after a failed payment, the end of access afterwards, and recovery (REQ-SUB-020 to 023,
026 to 028, 031). Payment stays simulated: no Stripe or other outside system (D-02, D-65, D-68).

## Decision
- **Jobs are allowed.** `SchedulingConfig` turns on Spring's scheduler unless
  `gameflix.jobs.enabled` is false (tests). Each job class is thin: `LifecycleJob` only calls
  `SubscriptionService.processDue(clock.instant())` every `gameflix.jobs.interval-seconds`
  (60 by default; 5 locally, D-95). All rules live in `processDue(now)`, so tests need no timer.
- **The lifecycle:** CANCELED past its end → EXPIRED; ACTIVE past its end → a RENEWAL invoice and
  one more interval when the simulated payment method is OK, or a FAILED invoice and GRACE when it
  is FAILING; GRACE for 7 days → PAST_DUE (no access). Each subscription is handled in its own
  try/catch: one failure is logged (id and exception class only) and the others continue.
- **Simulated payment method** per subscription, OK or FAILING, switched by the user on the
  account page ("Simulation only"); **recovery** from GRACE or PAST_DUE with simulated Pay/Decline.
- **Demo time travel:** `scripts/demo-time-travel.sh` moves dates in this project's Compose MySQL
  only; it is a demo tool, not a product feature.

## Consequences
- + Renewal, grace and expiry work without any outside payment system and can be shown live.
- + The access rule stays in one place (`EntitlementService.grantsAccess`, E-3).
- − With more than one Subscription container the job would run in each; there is one container.
- `subscription` has a `version` column (V4, optimistic locking; run 16 review): the job and a
  user's cancel or payment cannot overwrite each other; the losing job save is logged and retried
  next run, a losing user action gets 409 "This subscription changed at the same moment".
- − A renewal saves the subscription, then its invoice; a failure between them leaves a renewal
  without its invoice (logged; TD-22).
- − After a long outage the job catches up one interval per run (KNOWN_LIMITATIONS).
- − Dates move in steps of the job interval: a change can take up to that long to apply.
