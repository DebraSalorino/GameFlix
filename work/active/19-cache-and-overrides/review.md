# Review: 19-cache-and-overrides

Reviewer: independent code review (no part in the build). Branch `run/19-cache-and-overrides`,
`git diff main...HEAD`. Checked against spec.md (contract, AC-1 to AC-4), idea.md,
assumptions.md, SPEC-R2 7.1/7.7/7.8, D-74, D-75, D-99, rule E-3, architecture.md, conventions.md.

What I ran: `acceptance.sh` (15 passed, 0 failed, 0 skipped); subscription tests (193 run,
0 failures, 0 errors); read-only SQL (V7 applied successfully, the table matches the contract
with index `(user_id, game_id)`; plans Essential 1, Premium 2, Ultimate 3 sessions). I did not
run flow-check.sh (not allowed).

**There are no blockers.** The cache and override logic match the contract. Specific checks:
- **Cache key.** Catalog's `GameService.getAccessRules` uses only the game and `now`, never
  the caller, so a key of the game id alone is correct.
- **Unknown ids.** Only 200 answers are stored (404, 5xx and an empty body never are), so
  unknown ids cannot grow the map. Its size is limited to the number of published games.
- **Freshness.** An entry is fresh while `fetchedAt + s` is after now, so it is refetched at
  exactly 60 s.
- **`cache-seconds` 0 or negative.** Both turn the cache off.
- **Concurrency.** The map is a `ConcurrentHashMap`. Two requests that miss at the same moment
  both fetch, which is harmless.
- **Constructors.** Spring uses the `@Autowired` constructor. `recordPlay` is unchanged.
- **Tokens.** Subscription checks the JWT itself (`KeyIdJwtDecoder`), so serving rules from
  the cache skips no token check.
- **Overrides.** The override check is per (user, game), so a user cannot get past conditions
  1 and 2 without an override for this game. An override that expires exactly now does not
  count. GRACE keeps the plan's session limit; PAST_DUE with an override gets a limit of 1. The
  heartbeat uses the same method.
- **Tests.** No existing test was weakened; the old tests only gained the new constructor
  argument.

## Findings

1. **should-fix — `scripts/flow-check.sh:306-307`: the outage step can pass without an
   outage.**
   - **What is wrong:** the output and exit code of `docker compose stop catalog-service` are
     thrown away. If the stop fails (Docker CLI not on PATH, another Compose project name or
     context, a `WEB_BASE_URL` pointing at another stack), Catalog stays up. The second play is
     then granted by live Catalog, and the check prints `PASS play with Catalog stopped (rules
     from the cache)`.
   - **Why it matters:** AC-4 is the only end-to-end proof of REQ-ENT-026, and it can pass
     without testing the cache.
   - **Fix:** before the second play, assert that Catalog is down: `curl` of
     `$CATALOG_URL/actuator/health` must return `000`; otherwise `fail` and skip the play.

2. **should-fix — `scripts/flow-check.sh:309-315`: Catalog can be left stopped or unhealthy
   with no clear failure.**
   - (a) **The wait loop gives up silently.** After 60 tries (about 120 s) the loop ends with
     no `FAIL` line. Every later check (favorites, history, renewal, upgrade and so on) then
     fails with messages that do not point at the cause.
   - (b) **Nothing restarts Catalog after an interrupt.** The only `trap` removes the cookie
     jar (line 40). A Ctrl-C, or `verify.sh` being killed, between stop and start leaves this
     project's `catalog-service` stopped. A later demo or `verify.sh` then fails in confusing
     ways.
   - **Fix:**
     - Call `fail "catalog-service healthy again"` when the loop ends without `healthy`.
     - Add `docker compose start catalog-service` to the EXIT/INT trap while the service is
       stopped, for example behind a flag set just before the stop.
   - **Header comment (line 15):** it still says the script "only reads and creates data
     through the pages; it leaves the stack running". It now stops and starts a container,
     so the header should say so.

3. **should-fix — `docs/KNOWN_LIMITATIONS.md:45`: one effect of the cache is not recorded.**
   - **What is wrong:** the new row covers only tier and licensing changes. While an entry is
     fresh, the cache also hides a game being unpublished: a game set to DRAFT or ARCHIVED, or
     one that has lost its current tier. That game stays playable for up to 60 s. The
     heartbeat's D-98 rule (Catalog 404 → end the session as LICENSE_EXPIRED) is also delayed
     by up to 60 s.
   - **Why it matters:** this is a security-relevant lag on D-63, which says a DRAFT or
     ARCHIVED game "can never be played". Debra needs to be able to explain it.
   - **Fix:** add one sentence to the row, and mention it in D-99 or the walkthrough.

4. **should-fix — `subscription-service/src/main/java/com/gameflix/subscription/EntitlementService.java:257-259`
   and `CatalogClient.java:110-115`: two security decisions have no `// SECURITY:` marker.**
   - **What is wrong:** conventions.md requires the marker on each security decision. Two
     places lack it:
     - skipping conditions 1 and 2 for an override (the main grant path a user without a plan
       can reach);
     - serving rules without asking Catalog.
   - **Fix:** both need a `// SECURITY:` line. The first should say that the check is per
     (user, game) and that license and region still apply. The second should say that a stale
     entry is never served.

5. **nit — `EntitlementService.java:259`: the override is looked up even when it cannot
   matter.**
   - `hasOverride` runs a database query on every play and every heartbeat, including for a
     subscriber whose plan already passes conditions 1 and 2.
   - Asking only when condition 1 or 2 would fail gives the same results and saves a query on
     each heartbeat.
   - This is not a correctness problem. It is a simplicity and performance choice to note or
     change.

6. **nit — `subscription-service/src/test/java/com/gameflix/subscription/EntitlementServiceTest.java:1227-1228`:
   a test comment is wrong.**
   - The Javadoc of `lenientNoSubscriptionFor` says "a denial for license or region may come
     before the subscription is read". In the code, `checkConditionsOneToFour` always reads the
     subscription first.
   - The lenient stubbing is therefore unnecessary, and its comment does not describe the code
     Debra has to explain.

7. **nit — `CatalogClientCacheTest.java:118` (`catalogDown_withFreshEntry_servesTheEntry`):
   this test does not simulate an outage.**
   - It is the same scenario as `freshEntry_isUsedWithoutCallingCatalog`: one 200, then no
     expectation. "Catalog down" is never modelled.
   - It still proves that no call is made, so the behaviour is covered. But the name and the
     Rule/Sends text claim more than the test does.
   - Also missing are a boundary test at exactly 12:01:00 (must refetch) and a test that a 404
     removes an existing stale entry.

8. **nit — overrides are only tested through mocks.**
   - The strict `ExpiresAtAfter` boundary (`expires_at > now`) and the `Instant` ↔
     `DATETIME(6)` UTC round trip are never run against the database. The test "expired a
     second ago" only checks that the mock was asked with NOW.
   - The derived query name makes the boundary correct, and `serverTimezone=UTC` is set, so
     the risk is low. Run 21 (creating overrides) should add one live or integration check.

9. **nit — `docs/KNOWN_LIMITATIONS.md` (removed row, main:25): the record of the block
   override is gone.**
   - The deferred row "Entitlement overrides (grant or block one user) REQ-ADM-021, 022" was
     deleted in full.
   - Granting is now built, but blocking was deliberately left out (D-74), and nothing in
     KNOWN_LIMITATIONS now says so.
   - A short row, "Blocking overrides — not built (D-74)", would keep the record complete.

10. **nit — `EntitlementOverride.java`: `@Column` is not explained.** It is the first time the
    annotation appears in this file, and conventions.md asks for a one-line explanation. This
    matches the existing entities, though (for example `PlaySession`), so it is low priority.

## Resolution (by the builder, after the review)
1. Fixed: after stopping catalog-service the check asserts its health endpoint does not answer
   (`000`, PASS "catalog-service stopped for the cache check"); only then is the cached play
   tested; otherwise it FAILs.
2. Fixed: a FAIL "catalog-service healthy again" when it is not healthy after 120 s; an EXIT/INT/TERM
   trap starts catalog-service again while `CATALOG_STOPPED` is set; the header says the script
   stops and restarts it once.
3. Fixed: KNOWN_LIMITATIONS, D-99 and the walkthrough say an unpublished game can also stay
   playable for up to 60 seconds.
4. Fixed: `// SECURITY:` on the override path and on serving cached rules.
5. Fixed: the override is looked up only when the plan alone would refuse (no query on a normal
   play or heartbeat).
6. Fixed: the helper's comment.
7. Fixed: the test's wording is exact; new test `entryExactlySixtySecondsOld_isFetchedAgain`. The
   404 path is covered by `notFound_isNotCached`.
8. Noted for run 21 (an integration check of the expiry boundary when overrides can be created).
9. Fixed: "Blocking overrides are not built (D-74)" in KNOWN_LIMITATIONS.
10. Fixed: `@Column` explained in `EntitlementOverride`.
