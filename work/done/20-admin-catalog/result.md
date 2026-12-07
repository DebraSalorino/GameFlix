# Result: 20-admin-catalog

**Done.** Administrators manage the catalog from `/admin`: create games (DRAFT, with an initial tier
in effect now), edit them, publish, archive, delist (license ends now, with a confirmation box), and
add, change or remove future tier changes. Every change is audited in the same transaction (an edit
records only the changed fields). Non-administrators get the 404 page, also for malformed requests
(`AdminInterceptor`); "Admin" appears in the navigation only for administrators. (D-100)

- Acceptance: 15/15. Full verify: PASS, 123 flow checks. Tests: 698 (catalog 182, web 200).
- Review: 1 blocker (a tier-change delete that deleted nothing), 4 should-fix, 10 nits; all fixed
  except the in-memory admin list (TD-24). The flow check now removes a tier change and proves it gone.
- Flow-check change to run 19's cache step: pause instead of stop/start (D-101), after a restart
  once left Auth unable to reach Catalog (KNOWN_LIMITATIONS).
- Evidence: `docs/evidence/run-20-admin-catalog.txt`.
