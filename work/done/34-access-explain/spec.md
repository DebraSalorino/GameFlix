# Spec: 34-access-explain

Traces to `idea.md` (Behavior; Done when 1 to 5); docs/SPEC.md section 7 (order and reason codes);
SPEC-R2 sections 7.1 and 7.8 (grace, overrides); rule E-3.

## Contract
| Part | Shape |
|---|---|
| Endpoint | `GET /api/v1/access-check?gameId={id}` in Subscription (`AccessCheckController`), bearer token required (401 without), `profileId` not required. 200 → `AccessCheckResponse(Long gameId, boolean allowed, String reasonCode, List<AccessCondition> conditions)`; `AccessCondition(String key, boolean passed, String detail)`. `gameId` missing or not a number → 400. |
| Order | `conditions` always has five entries in this order: SUBSCRIPTION, PLAN, AVAILABILITY, REGION, SESSIONS. `allowed` is true only when all five pass; `reasonCode` is null when allowed, else the reason code of the first failed condition in SPEC.md order, with SUBSCRIPTION and PLAN read together as the play decision does: no plan that grants access and no override → NO_SUBSCRIPTION; a plan that grants access but too low a tier and no override → TIER_TOO_LOW; then LICENSE_EXPIRED, REGION_BLOCKED, SESSION_LIMIT. |
| Details | SUBSCRIPTION: passed when `grantsAccess` (or an override covers the game). ACTIVE → "Active until {Month d, yyyy}" (`periodEnd`); CANCELED with access → "Canceled; access until {date}"; GRACE with access → "Payment failed; access until {graceStartedAt + 7 days}"; no access and an override → "Granted by support until {expiresAt}"; GRACE past 7 days or PAST_DUE → "Payment failed; access ended"; ACTIVE or CANCELED past `periodEnd` → "Ended on {date}" (added after the review); otherwise "No active subscription". PLAN: plan covers → "{plan name} covers this game"; override → "Granted by support until {date}"; plan too low → "{plan name} does not include {required plan name} games"; no plan → "No plan". AVAILABILITY: passed → "In the catalog until {licenseEnd date}"; not yet started → "Not in the catalog yet"; ended or dates missing → "Not in the catalog". REGION: passed → "Available in {region display name}"; else "Not available in {region display name}" (or "No region on your account" when the token has none). SESSIONS: "{active} of {limit} in use", passed when active < limit; with no plan and no override the limit shown is 0 and it does not pass. Dates in UTC, English month names ("December 21, 2026"). |
| Region names | New migration `V9__region_display_name.sql`: `region_currency.display_name VARCHAR(40) NULL`, filled for existing rows (US "the United States", EU "the European Union", UK "the United Kingdom"); `DataSeeder` seeds the same names. A missing name shows the code. |
| Plan names | From `Plan.getName()` and `requiredPlanName` (the plan table), not hard-coded. |
| Side effects | `explain` saves no `PlaySession`, changes no session, and never calls `catalogClient.recordPlay`. |
| Errors | Catalog 404 → 404 `{"message":"Game not found"}` (DRAFT games are not published, so 404); Catalog unreachable → 503 as for play. |
| Override expiry | `EntitlementOverrideRepository.findFirstByUserIdAndGameIdAndExpiresAtAfterOrderByExpiresAtDesc(userId, gameId, now)` gives the date shown. |
| Shared logic | `EntitlementService.explain(CurrentUser, Long gameId, String authorizationHeader)` uses the same private condition methods as `startSession` (`grantsAccess`, `tierCovers`, `hasOverride`, `licenseActive`, `regionPermitted`, the active-session count and `sessionLimit`). |
| Contract | `docs/api/subscription.openapi.json` gains the path (operationId `checkAccess`) with the two schemas. |

## Acceptance criteria
- **AC-1** `scripts/verify.sh` passes, including the API contract test.
- **AC-2** `EntitlementServiceTest` (new `explain` tests): all pass (Premium on tier 2, details as above); Essential on Premium game → PLAN false, "Essential does not include Premium games", TIER_TOO_LOW, other four reported; no subscription → SUBSCRIPTION false "No active subscription", PLAN false, SESSIONS "0 of 0", NO_SUBSCRIPTION; override without plan → SUBSCRIPTION and PLAN true "Granted by support until …"; GRACE → SUBSCRIPTION true "Payment failed; access until …".
- **AC-3** For each single-failure case (no subscription, tier, licence, region, sessions) `explain`'s `allowed` and `reasonCode` equal what `startSession` throws (or not).
- **AC-4** `explain` saves no `PlaySession` and never calls `recordPlay` (Mockito `never()`).
- **AC-5** Web-slice tests: 401 without a token; 404 `{"message":"Game not found"}` when Catalog answers 404 (a DRAFT game).
- **AC-6** Flow check `check_access_check` (after `check_game_by_plan`): with the flow user's access token (from the cookie jar), `GET $SUBSCRIPTION_URL/api/v1/access-check?gameId=$LANTERN_ID` answers `"allowed":true`, and `?gameId=$STARFALL_ID` (tier 3) answers `"reasonCode":"TIER_TOO_LOW"`; neither starts a session.
- **AC-7** `subscription-service/schema.sql` shows `display_name` on `region_currency`; a walkthrough `docs/walkthroughs/access-check.md` exists.
