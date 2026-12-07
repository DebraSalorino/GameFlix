# Walkthrough: administrator catalog management (run 20)

SPEC-R2 3.2, 6.6, 8.3; REQ-ADM-001 to 003, 007 to 016; rule E-7; D-100.

## Creating and publishing a game
| Step | File · method | What happens |
|---|---|---|
| 1 | web `AdminInterceptor.preHandle`, then `AdminPageController.createGame` | The interceptor asks `AuthClient.me` for the role: not signed in → sign in; not ADMIN → the 404 page, before any parameter is read. The controller checks both date-times (`dateErrors`, each under its own field), then turns the form into Catalog's JSON (`bodyFrom`; UTC date-times). |
| 2 | catalog `SecurityConfig` | `/api/v1/admin/**` is ADMIN only (E-7): a USER token gets 403. |
| 3 | `AdminGameController.createGame` → `AdminGameService.createGame` | Bean Validation (slug pattern, lengths); then: initial tier given, license end after start, every genre known, slug free (409). `new Game(... DRAFT ...)` plus `addTierEntry(initialTier, now)`; `saveCheckingSlug` (`saveAndFlush`: a slug taken at the same moment is 409 too); audit GAME_CREATED. The method is `@Transactional`: the game and its audit row are saved together. |
| 4 | web → `/admin/games/{id}?created` | The game page: status buttons, Delist, edit form, tier schedule. |
| 5 | `AdminGameService.changeStatus` | PUBLISHED → `GameService.isVisible` lets the public see it; ARCHIVED hides it again. Audit GAME_STATUS_CHANGED `{"status"}` before and after. |

## Editing
`updateGame` compares the editable fields before and after (`fields`) and audits GAME_UPDATED
with only the changed ones, for example before `{"title":"Frost Harbor"}`, after
`{"title":"Frost Harbour"}`. `delist` sets the license end to now (GAME_DELISTED); a license that has not started yet is 409
(archive instead). On the page, Delist needs a ticked confirmation box. `DELETE
/api/v1/admin/games/{id}` answers 405 "Games cannot be deleted. Archive the game instead."

## Tier schedule
`addTierEntry` needs a future `effectiveFrom` (400 otherwise). `updateTierEntry` and
`deleteTierEntry` first `findChangeableEntry`: unknown → 404, already in effect → 409 "A tier change
that has taken effect cannot be changed". `deleteTierEntry` removes the entry from its game's set
before deleting it: inside the one transaction, an entry left in the set would be saved again by the
game's cascade and the delete would silently not happen (found by the run 20 review; the flow check
now removes an entry and reads the page again to prove it is gone). `GameService.currentTierRank` reads the schedule (E-2), so
a change reaches the public catalog when its moment comes, and play within the 60-second cache.

Tests: `AdminGameServiceTest`, `AdminGameControllerSecurityTest`, `AdminPagesWebTest`,
`ProfileCheckTest`; flow check `check_admin_catalog`.
