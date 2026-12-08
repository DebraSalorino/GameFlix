# Access explanation endpoint

## Goal
Let the game page show a signed-in user exactly why they can or cannot play, using the real
access decision, without starting a session.

## Who it is for
Signed-in users on the game page; Debra, demonstrating the five-condition decision on screen.

## Behavior
`GET /api/v1/access-check?gameId=5` (token; `profileId` not required) → 200:

```json
{"gameId":5,"allowed":true,"reasonCode":null,
 "conditions":[
  {"key":"SUBSCRIPTION","passed":true,"detail":"Active until December 31, 2026"},
  {"key":"PLAN","passed":true,"detail":"Premium covers this game"},
  {"key":"AVAILABILITY","passed":true,"detail":"In the catalog until December 21, 2026"},
  {"key":"REGION","passed":true,"detail":"Available in the United States"},
  {"key":"SESSIONS","passed":true,"detail":"1 of 2 in use"}]}
```

- It evaluates all five conditions (it does not stop at the first failure) by calling the
  same private condition methods that `decide` uses (E-3). `allowed` and `reasonCode` are what
  a play request would answer right now: the first failed condition in the fixed order.
- Examples: an Essential subscriber on a Premium game → PLAN `passed` false, detail
  "Essential does not include Premium games", `reasonCode` TIER_TOO_LOW, the others still
  reported. No subscription → SUBSCRIPTION false, "No active subscription", PLAN false,
  SESSIONS "0 of 0". A user with an unexpired override → SUBSCRIPTION and PLAN true with detail
  "Granted by support until {date}". A subscription in GRACE → SUBSCRIPTION true, "Payment
  failed; access until {date}".
- It creates no session, writes nothing, and records no play history.
- Failure cases: unknown or non-published game → 404 `{"message":"Game not found"}`; Catalog
  unreachable with nothing cached → 503 as for play; no token → 401.

## Out of scope
The page that shows it (run 35). Any change to the decision itself.

## Constraints
The order and reason codes stay exactly as in SPEC.md section 7. Region and plan names in
`detail` come from the stored region names and plan names, not hard-coded text. Add the
endpoint to `docs/api/subscription.openapi.json` (the contract test requires it).

## Depends on
30-design-foundation.

## Done when
1. `scripts/verify.sh` passes, including the API contract test.
2. `EntitlementServiceTest`: one test per example above, plus one proving that `explain` and
   `decide` agree on `allowed` and `reasonCode` for each of the five single-failure cases.
3. A test proves `explain` saves no `PlaySession` and never calls the play-history client.
4. Web-slice tests: 401 without a token; 404 for a DRAFT game.
5. `flow-check.sh` gains: a Premium user's check for a tier-1 game is allowed; the same user's
   check for a tier-3 game reports TIER_TOO_LOW.
