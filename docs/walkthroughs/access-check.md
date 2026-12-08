# Walkthrough: the access explanation (run 34)

`GET /api/v1/access-check?gameId=5` with a token → `AccessCheckController.check` →
`EntitlementService.explain`. It answers why the caller can or cannot play a game now, without
playing it; the game page's "Your access" checklist (run 35) shows it.

## 1. Same rules as playing (rule E-3)
`explain` fetches the game's rules from Catalog exactly as `startSession` does (404 unknown or
unpublished game, 503 Catalog unreachable), then calls the same private methods:
`grantsAccess` (condition 1), `tierCovers` (2), `hasOverride` (the support override that only
counts when the plan alone would refuse), `licenseActive` (3), `regionPermitted` (4) and
`countActiveSessions` with `sessionLimit` (5; `countActiveSessions` was taken out of
`underSessionLimit` so both use it). Unlike playing, it does not stop at the first failure.

## 2. The answer
`AccessCheckResponse(gameId, allowed, reasonCode, conditions)`, five `AccessCondition(key,
passed, detail)` in the order SUBSCRIPTION, PLAN, AVAILABILITY, REGION, SESSIONS. `reasonCode`
is the first failure, read as `checkConditionsOneToFour` reads it: no plan → NO_SUBSCRIPTION, a
plan too low → TIER_TOO_LOW (unless an override applies), then LICENSE_EXPIRED,
REGION_BLOCKED, SESSION_LIMIT. Details, with dates in UTC ("December 21, 2026"):

| Key | Examples |
|---|---|
| SUBSCRIPTION | "Active until …", "Canceled; access until …", "Payment failed; access until …" (GRACE), "Granted by support until …", "Payment failed; access ended", "Ended on …", "No active subscription" |
| PLAN | "Premium covers this game", "Essential does not include Premium games", "Granted by support until …", "No plan" |
| AVAILABILITY | "In the catalog until …", "Not in the catalog yet", "Not in the catalog" |
| REGION | "Available in the European Union" (from `region_currency.display_name`, V9), "Not available in …", "No region on your account" |
| SESSIONS | "1 of 2 in use"; with no plan and no override "0 of 0 in use" |

Plan names come from the plan table; the override date from
`findFirstByUserIdAndGameIdAndExpiresAtAfterOrderByExpiresAtDesc`.

## 3. What it never does
It saves no `PlaySession`, changes none, and never calls `recordPlay` (tested).

## Tests
`AccessExplainTest` (examples; `explain` agrees with `startSession` for each single failure; no
writes), `AccessCheckControllerTest` (401, 404, 400, JSON shape), `ApiContractTest`, flow check
`check_access_check`.

## Try it
Sign in, then (the token is the `gf_token` cookie)
`curl -H "Authorization: Bearer $TOKEN" "localhost:8083/api/v1/access-check?gameId=5"`.
