# Walkthrough: administrator catalog management (run 20)

SPEC-R2 3.2, 6.6, 8.3; REQ-ADM-001 to 003, 007 to 016; rule E-7; D-100.

## Creating and publishing a game
| Step | File · method | What happens |
|---|---|---|
| 1 | web `AdminPageController.createGame` | `requireAdmin` (`AuthClient.me` role ADMIN, else the 404 page). The form becomes Catalog's JSON (`bodyFrom`; UTC date-times). |
| 2 | catalog `SecurityConfig` | `/api/v1/admin/**` is ADMIN only (E-7): a USER token gets 403. |
| 3 | `AdminGameController.createGame` → `AdminGameService.createGame` | Bean Validation (slug pattern, lengths); then: initial tier given, license end after start, every genre known, slug free (409). `new Game(... DRAFT ...)` plus `addTierEntry(initialTier, now)`; saved; audit GAME_CREATED. |
| 4 | web → `/admin/games/{id}?created` | The game page: status buttons, Delist, edit form, tier schedule. |
| 5 | `AdminGameService.changeStatus` | PUBLISHED → `GameService.isVisible` lets the public see it; ARCHIVED hides it again. Audit GAME_STATUS_CHANGED `{"status"}` before and after. |

## Editing
`updateGame` compares the editable fields before and after (`fields`) and audits GAME_UPDATED
with only the changed ones, for example before `{"title":"Frost Harbor"}`, after
`{"title":"Frost Harbour"}`. `delist` sets the license end to now (GAME_DELISTED). `DELETE
/api/v1/admin/games/{id}` answers 405 "Games cannot be deleted. Archive the game instead."

## Tier schedule
`addTierEntry` needs a future `effectiveFrom` (400 otherwise). `updateTierEntry` and
`deleteTierEntry` first `findChangeableEntry`: unknown → 404, already in effect → 409 "A tier change
that has taken effect cannot be changed". `GameService.currentTierRank` reads the schedule (E-2), so
a change reaches the public catalog when its moment comes, and play within the 60-second cache.

Tests: `AdminGameServiceTest`, `AdminGameControllerSecurityTest`, `AdminPagesWebTest`,
`ProfileCheckTest`; flow check `check_admin_catalog`.
