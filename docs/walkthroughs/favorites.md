# Walkthrough: favorites (run 13)

SPEC-R2 6.2, 8.2, 8.4; REQ-CAT-012, 013; D-92.

## Adding from a catalog card
| Step | File · method | What happens |
|---|---|---|
| 1 | web `CatalogPageController.home` → `addFavoriteModel` | Signed in: `CatalogClient.listFavorites`; the ids decide each card's button ("Add to favorites" or "Remove from favorites"). A 409 (no profile) → no buttons. `returnTo` = this page's path and query. |
| 2 | browser | The card's small form posts to `/favorites/{gameId}` with `returnTo`. |
| 3 | web `FavoritePageController.addFavorite` | No cookie → `/login`. `CatalogClient.addFavorite` (PUT); a 409 → `/profiles`; else redirect to `returnTo` if it is a local path (`safeReturnTo`). |
| 4 | catalog `SecurityConfig` | USER or ADMIN token → `CurrentUser` (E-1). |
| 5 | catalog `FavoriteController.add` → `FavoriteService.add` | No `profileId` → `ProfileRequiredException` (409 "Choose a profile first"). The game must be visible (`GameService.isVisible`) else 404. Already a favorite → nothing; else save (`Favorite` with key (profile, game), the user id and now). |

## The favorites page
`FavoritePageController.favorites`: no cookie → `/login`; `ProfileCheck.hasSelectedProfile`
false → `/profiles`; else `listFavorites` → `favorites.html`. Catalog's `FavoriteService.list`
returns this account's and profile's rows, newest first, each with `available` from
`isVisible`; the page greys unavailable games with "No longer available" and has a Remove form
(`removeFavorite` → DELETE).

Tests: `FavoriteServiceTest`, `FavoriteControllerSecurityTest`, `FavoritePagesTest`,
`FavoritePagesWebTest`, `FavoriteButtonsWebTest`; flow check `check_favorites`.
