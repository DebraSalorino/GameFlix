# Result: 28-release-documents

**Done.** The documents describe what release 2 actually built (runs 01 to 27, all done, none
blocked): README (release 2 components, every variable, scripts and demo tools, administrator,
fallback to `v1.0-demo`), RUNBOOK (start, stop, logs, fresh data, roll back to a tag, key rotation,
jobs switch, time travel), KNOWN_LIMITATIONS (built features removed from "deferred"; email,
password reset, Stripe, HTTPS kept with SRS numbers), TECH_DEBT (TD-01 closed, TD-02/05/07/08/13/20/23
updated, TD-29 CSRF), TEST_REPORT (938 tests: auth 223, catalog 207, subscription 240, web 268),
AI_DISCLOSURE, module READMEs, CHANGELOG `## 2.0.0`, one line atop SPEC.md, `SESSION_STALE_SECONDS`
in `.env.example`, a walkthrough index, and STATUS rewritten.

- **Fresh clone** (AC-9): a clone in an empty folder reached five healthy containers in 31 s with
  the README's commands only, and `scripts/flow-check.sh` passed 145 of 145
  (`docs/evidence/run-28-fresh-clone.txt`).
- Acceptance: 123/123. Final `scripts/verify.sh` (full): PASS, `TOTAL: 145 passed, 0 failed`,
  `VERIFY FULL: PASS`.
- Review: 0 blockers, 5 should-fix, 6 nits; all fixed (`review.md`).
- Also changed: the status cells of D-108 to D-110 normalized to "Pending review".

## Known gaps
- CI not readable by Claude Code (no `gh`, private repository): Debra checks it.
- Found, not changed (documents only): `compose.yaml` does not pass `GAMEFLIX_JOBS_ENABLED`, though
  two `application.properties` comments say it works in Compose (STATUS question 3).

## Other ideas (not built)
- The `user_id` indexes of TD-28; wiring `GAMEFLIX_JOBS_ENABLED` through Compose.
