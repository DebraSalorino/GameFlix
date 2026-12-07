# Spec: 19-cache-and-overrides

SPEC-R2 7.1 (`entitlement_override`), 7.7, 7.8; REQ-ENT-025 to 027; REQ-ADM-005, 021, 022; D-74,
D-75; rule E-3. Every criterion traces to `idea.md`. All in `subscription-service`
(`com.gameflix.subscription`).

## Contract

| Type | Shape |
|---|---|
| `CatalogClient` | Constructor `CatalogClient(@Value("${gameflix.catalog.base-url}") String catalogBaseUrl, Clock clock, @Value("${gameflix.entitlement.cache-seconds}") long cacheSeconds)`. `getAccessRules(gameId, header)`: when `cacheSeconds > 0` and an entry for the game was fetched less than `cacheSeconds` ago (fresh while `fetchedAt + cacheSeconds` is after now), it is returned without calling Catalog. Otherwise Catalog is called: success → stored with `fetchedAt` = now and returned; 404 → the game's entry is removed and `ApiException` 404 "Game not found" (never cached); unreachable/5xx/other → `ApiException` 503 "GameFlix cannot check access right now. Please try again." (any stale entry is not used). `cacheSeconds` 0 → never stored, always calls. Thread-safe map (`ConcurrentHashMap`), no new dependency. A package-private constructor `CatalogClient(String catalogBaseUrl, Clock clock, long cacheSeconds, RestClient.Builder builder)` lets tests bind a `MockRestServiceServer`. |
| Property | `gameflix.entitlement.cache-seconds=${ENTITLEMENT_CACHE_SECONDS:60}` (commented). |
| Migration `V7__entitlement_override.sql` | Table `entitlement_override`: `id` BIGINT AUTO_INCREMENT PK, `user_id` BIGINT NOT NULL, `game_id` BIGINT NOT NULL, `reason` VARCHAR(200) NOT NULL, `expires_at` DATETIME(6) NOT NULL, `created_by` BIGINT NOT NULL, `created_at` DATETIME(6) NOT NULL; index (`user_id`, `game_id`). |
| `EntitlementOverride` (`@Entity`) | Constructor `EntitlementOverride(Long userId, Long gameId, String reason, Instant expiresAt, Long createdBy, Instant createdAt)`; getters for every field and `getId`. |
| `EntitlementOverrideRepository extends JpaRepository<EntitlementOverride, Long>` | `boolean existsByUserIdAndGameIdAndExpiresAtAfter(Long userId, Long gameId, Instant moment)`. |
| `EntitlementService` | Constructor gains `EntitlementOverrideRepository entitlementOverrideRepository` as the last parameter. One more private method `hasOverride(CurrentUser user, Long gameId, Instant now)` (E-3). In the shared conditions 1–4: an unexpired override for (user, game) makes conditions 1 and 2 pass; conditions 3 (license) and 4 (region) still apply. Session limit: the plan's limit when the user's current subscription grants access, otherwise 1. The heartbeat uses the same check. |

## Acceptance criteria
| # | Criterion | Traces to |
|---|---|---|
| AC-1 | Cache with a fixed clock: a fresh entry is used without calling Catalog (12:00:00 then 12:00:30); an expired one is fetched again (12:01:01); Catalog down with a fresh entry → served; down with none → 503 with the message; 404 not cached; cache-seconds 0 always calls. | Behavior (cache); Done 2 |
| AC-2 | Override: no subscription + unexpired override for game 9 (tier 3) → granted with session limit 1; the same user on game 4 → NO_SUBSCRIPTION; an override expired a second ago → NO_SUBSCRIPTION; override but region not permitted → REGION_BLOCKED; (also) license outside the window → LICENSE_EXPIRED; the heartbeat honours the override. | Behavior (override); Done 3 |
| AC-3 | KNOWN_LIMITATIONS records the up-to-60-seconds delay; TD-08 updated. | Constraints |
| AC-4 | `flow-check.sh`: play a game, stop `catalog-service`, play the same game again within 60 seconds (granted), start the service again; `scripts/verify.sh` passes. | Done 1, 4 |
