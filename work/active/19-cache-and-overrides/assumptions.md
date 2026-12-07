# Assumptions: 19-cache-and-overrides

1. **The cache key is the game id only**: access rules are the same for every user, although the
   call carries the caller's token. (D-99)
2. **A stale entry is never used**, even when Catalog is down (SPEC-R2 7.7: "no fresh entry →
   503"); a 404 removes the game's entry. (D-99)
3. **With an override and a plan that grants access**, the plan's session limit applies; with an
   override and no such plan, the limit is 1 (SPEC-R2 7.8).
4. **The heartbeat uses the cache too**, so a session survives a short Catalog outage.
5. **The flow check stops and starts this project's own `catalog-service`** with `docker compose`
   from the project folder and waits until it is healthy again.
6. **Tests written first and seen failing** (compile errors only on contract symbols; acceptance
   2 of 7 before the code).
