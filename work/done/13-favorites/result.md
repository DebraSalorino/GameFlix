# Result: 13-favorites

**Status:** done · SPEC-R2 6.2, 8.2, 8.4; REQ-CAT-012, 013; D-92

## What was built
- Catalog: V4 `favorite` (profile, game key; user id); `GET/PUT/DELETE /api/v1/favorites`; 409
  "Choose a profile first" without a profile; only visible games; unavailable ones listed with
  `available` false.
- Web: favorite buttons on catalog cards and the game page (only with a profile; failures hide
  them), `/favorites` page (greyed "No longer available"), "Favorites" in the navigation.
- Flow check: 5 new checks (86). Tests: 332 → 378.

## Final verify output
```
== 1/4 MySQL for the auth integration tests ==
== 2/4 Tests: compile, unit tests, integration tests, package ==
== 3/4 Build the JARs and start the whole stack ==
== 4/4 End-to-end flow check ==
TOTAL: 86 passed, 0 failed
VERIFY FULL: PASS
```
Acceptance: `TOTAL: 9 passed, 0 failed, 0 skipped`.

## For Debra to check
- `/favorites` and the buttons in a browser (keyboard, screen reader names).

## Known gaps
- One extra Catalog call per signed-in catalog page, one query per favorite (TD-20); a deleted profile's favorites stay until run 14.
