# Spec: 13-favorites

SPEC-R2 6.2, 8.2 (favorites rows), 8.4; REQ-CAT-012, 013; rule E-1. Every criterion traces to
`idea.md`.

## Contract: catalog-service (package `com.gameflix.catalog`)

| Type | Shape |
|---|---|
| Migration `V4__favorite.sql` | Table `favorite`: `profile_id` BIGINT NOT NULL, `game_id` BIGINT NOT NULL (FK `game.id`), `user_id` BIGINT NOT NULL, `created_at` DATETIME(6) NOT NULL; PRIMARY KEY (`profile_id`, `game_id`); index on (`user_id`, `profile_id`). |
| `Favorite` (`@Entity`, table `favorite`) | `@EmbeddedId Favorite.Key id` where `Favorite.Key` is a nested `@Embeddable` `record Key(Long profileId, Long gameId)`. Constructor `Favorite(Long profileId, Long gameId, Long userId, Instant createdAt)`; getters `getProfileId()`, `getGameId()`, `getUserId()`, `getCreatedAt()`. |
| `FavoriteRepository extends JpaRepository<Favorite, Favorite.Key>` | `List<Favorite> findByUserIdAndIdProfileIdOrderByCreatedAtDesc(Long userId, Long profileId)`. |
| `ProfileRequiredException` | `RuntimeException`; `GlobalExceptionHandler` → 409 `{"message":"Choose a profile first"}`. |
| `dto.FavoriteResponse` | `record FavoriteResponse(Long gameId, String title, String shortDescription, String coverImage, List<String> genres, Integer tierRequired, boolean leavingSoon, boolean available)`. `tierRequired` null only when the game has no tier in effect. |
| `FavoriteService` (`@Service`) | Constructor `FavoriteService(FavoriteRepository favoriteRepository, GameRepository gameRepository, GameService gameService, Clock clock)`. `List<FavoriteResponse> list(CurrentUser user)`; `void add(CurrentUser user, Long gameId)`; `void remove(CurrentUser user, Long gameId)`. Each throws `ProfileRequiredException` when `user.profileId()` is null. `add`: the game must be visible (`GameService.isVisible`), else `GameNotFoundException` (404 "Game not found"); an existing favorite is left as it is (no second row, `created_at` unchanged). `remove`: deletes the row of this user's profile if present; 204 either way. `list`: this user's profile only, newest favorite first; `available` = `isVisible(game, now)`. |
| `FavoriteController` | `GET /api/v1/favorites` → 200 list; `PUT /api/v1/favorites/{gameId}` → 204; `DELETE /api/v1/favorites/{gameId}` → 204. Caller from `@AuthenticationPrincipal CurrentUser`. USER or ADMIN token (SERVICE 403, none 401). |

## Contract: web-frontend (package `com.gameflix.web`)

| Type | Shape |
|---|---|
| `dto.FavoriteGame` | `record FavoriteGame(Long gameId, String title, String shortDescription, String coverImage, List<String> genres, Integer tierRequired, boolean leavingSoon, boolean available)`. |
| `CatalogClient` | `List<FavoriteGame> listFavorites(String token)`, `void addFavorite(String token, Long gameId)`, `void removeFavorite(String token, Long gameId)`. |
| `FavoritePageController` (`@Controller`) | Constructor `FavoritePageController(CatalogClient catalogClient, TokenCookie tokenCookie, ProfileCheck profileCheck)`. `GET /favorites`: no token → `redirect:/login`; `!profileCheck.hasSelectedProfile(token)` → `redirect:/profiles`; else view `favorites`, model `favorites`. `POST /favorites/{gameId}` (add) and `POST /favorites/{gameId}/remove`, each with optional form field `returnTo`: no token → `redirect:/login`; a 409 from Catalog → `redirect:/profiles`; else `redirect:` + `returnTo` when it starts with `/` and not `//`, otherwise `redirect:/favorites`. |
| Catalog and game pages | When signed in, `CatalogPageController` asks `listFavorites`; a 409 (no profile) means no favorite buttons. Model `favoriteIds` (set of game ids) and `showFavorites` (boolean). Each card and the game page then show a small POST form: "Add to favorites" or "Remove from favorites" (button text names the game for screen readers), `returnTo` = the current page. |
| `templates/favorites.html` | "Favorites" heading; each game with title link (when available), cover, a "Remove" form; unavailable ones greyed (`text-muted`/opacity) with "No longer available"; empty state "No favorites yet."; landmarks; no JavaScript. |
| Navigation | "Favorites" link to `/favorites` when signed in. |

## Acceptance criteria
| # | Criterion | Traces to |
|---|---|---|
| AC-1 | Add twice → one row; remove → gone; hidden/unknown game → 404; unavailable game listed with `available` false; another profile's list is separate. | Behavior 1–4, 6; Done 2 |
| AC-2 | Token without `profileId` → 409 "Choose a profile first"; no token → 401; SERVICE → 403. | Behavior 5; Done 3 |
| AC-3 | `/favorites` redirects to `/profiles` without a selected profile; lists favorites with "No longer available" for unavailable ones. | Behavior 7; Done 4 |
| AC-4 | Favorite buttons on cards and the game page with a selected profile; none without; "Favorites" in the navigation. | Behavior 7 |
| AC-5 | `flow-check.sh`: favorite a game, see it on `/favorites`, remove it; `scripts/verify.sh` passes. | Done 1, 5 |
