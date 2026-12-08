# Result: 22-audit-viewer

**Done.** `/admin/audit` shows the audit logs of Auth, Catalog and Subscription in one table, newest
first, 50 rows per page, with a one-service filter. Paging across the services is exact; rows of the
same request are marked "same request"; an unreachable service is named while the others are
shown; a 401 is not hidden. Read-only, no JavaScript, values escaped. (D-103)

- Acceptance: 18/18. Full verify: PASS, 133 flow checks (this run's `GAME_CREATED` and
  `OVERRIDE_CREATED` on the page; the Auth filter shows Auth rows only).
- Review: no blockers, 3 should-fix (an unbounded page loop, a flow-check false PASS, stale
  records), 6 nits; all fixed or recorded.
- Evidence: `docs/evidence/run-22-audit-viewer.txt`.
