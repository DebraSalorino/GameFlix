# Walkthrough: access-rules cache and entitlement overrides (run 19)

SPEC-R2 7.7, 7.8; REQ-ENT-025 to 027; REQ-ADM-005, 021, 022; D-74, D-75, D-99.

## The cache
| Step | File · method | What happens |
|---|---|---|
| 1 | `EntitlementService.startSession` or `heartbeat` | Asks `CatalogClient.getAccessRules(gameId, header)`. |
| 2 | `CatalogClient.getAccessRules` | An entry for the game fetched less than `cache-seconds` (60) ago → returned, no call. |
| 3 | same | Otherwise Catalog is called: rules → stored with the time and returned; 404 → the entry is removed, 404 passed on; unreachable/5xx → 503 "GameFlix cannot check access right now. Please try again." (an old entry is not used). |

So a play at 12:00:00 calls Catalog, at 12:00:30 it does not (even if Catalog is down), and at
12:01:01 it calls again. A tier or licensing change, or a game being unpublished, can take up to
60 seconds to reach the decision (KNOWN_LIMITATIONS).

## Overrides
`EntitlementService.checkConditionsOneToFour`: the plan counts only if `grantsAccess`;
`hasOverride` (`EntitlementOverrideRepository.existsByUserIdAndGameIdAndExpiresAtAfter(user, game,
now)`) skips condition 1 (subscription) and 2 (tier); condition 3 (license) and 4 (region) still
apply; `sessionLimit` is the plan's, or 1 without a plan. The heartbeat uses the same method.
Overrides are created by administrators (run 21).

Tests: `CatalogClientCacheTest`, `EntitlementServiceTest` (run 19 section); flow check
`check_rules_cache`.
