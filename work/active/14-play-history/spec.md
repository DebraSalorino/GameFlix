# Spec: 14-play-history

SPEC-R2 6.3, 6.5 (library delete), 4.4 (profile delete asks Catalog first), 8.2 (history page,
"Popular on GameFlix"); REQ-CAT-007, 008, 019; REQ-ACC-035. Every criterion traces to `idea.md`.

## Contract: catalog-service (`com.gameflix.catalog`)

| Type | Shape |
|---|---|
| Migration `V5__play_history.sql` | Table `play_history`: `profile_id` BIGINT NOT NULL, `game_id` BIGINT NOT NULL (FK `game.id`), `user_id` BIGINT NOT NULL, `first_played_at` DATETIME(6) NOT NULL, `last_played_at` DATETIME(6) NOT NULL, `play_count` INT NOT NULL; PRIMARY KEY (`profile_id`,`game_id`); index (`user_id`,`profile_id`). |
| `PlayHistory` (`@Entity`) | `@EmbeddedId PlayHistory.Key id`, nested `@Embeddable record Key(Long profileId, Long gameId)`; constructor `PlayHistory(Long profileId, Long gameId, Long userId, Instant firstPlayedAt)` (last = first, count 1); getters `getProfileId`, `getGameId`, `getUserId`, `getFirstPlayedAt`, `getLastPlayedAt`, `getPlayCount`; `void recordPlay(Instant when)` (count + 1, last = when). |
| `PlayHistoryRepository extends JpaRepository<PlayHistory, PlayHistory.Key>` | `List<PlayHistory> findByUserIdAndIdProfileIdOrderByLastPlayedAtDesc(Long userId, Long profileId)`; `List<GamePlayCount> totalPlaysPerGame()` (JPQL `SELECT new com.gameflix.catalog.dto.GamePlayCount(h.id.gameId, SUM(h.playCount)) FROM PlayHistory h GROUP BY h.id.gameId`); `@Modifying` `int deleteByUserAndProfile(Long userId, Long profileId)` (JPQL delete). |
| `FavoriteRepository` | adds `@Modifying` `int deleteByUserAndProfile(Long userId, Long profileId)` (JPQL delete). |
| dto | `record GamePlayCount(Long gameId, Long totalPlays)`; `record PlayHistoryRequest(Long gameId)`; `record PlayHistoryResponse(Long gameId, String title, String coverImage, Instant lastPlayedAt, int playCount, boolean available)`. |
| `PlayHistoryService` (`@Service`) | Constructor `PlayHistoryService(PlayHistoryRepository playHistoryRepository, FavoriteRepository favoriteRepository, GameRepository gameRepository, GameService gameService, Clock clock)`. `void recordPlay(CurrentUser user, Long gameId)`: no profile → `ProfileRequiredException`; unknown game or null id → `GameNotFoundException`; first play saves a new row; later plays call `recordPlay(now)` on the row and save it. `List<PlayHistoryResponse> list(CurrentUser user)`: no profile → `ProfileRequiredException`; this user's and profile's rows, newest `lastPlayedAt` first; `available` = `GameService.isVisible`. `List<GameSummaryResponse> popular()`: visible games ordered by total plays (high first), then newest release (then id); at most 4; games never played count 0 (so with no history it is the 4 newest visible games). `void deleteLibrary(CurrentUser user, Long profileId)` (`@Transactional`): deletes favorites and history where `user_id` = `user.userId()` and `profile_id` = `profileId`. |
| `GameService` | `GameSummaryResponse toSummary(Game game, Instant now)` becomes package-visible (used by `popular`). |
| `PlayHistoryController` | `POST /api/v1/play-history` (body `PlayHistoryRequest`) → 204; `GET /api/v1/play-history` → 200; `DELETE /api/v1/profiles/{profileId}/library` → 204. USER or ADMIN token. |
| `GameController` | `GET /api/v1/games/popular` → 200 list (public, no token). |

## Contract: auth-service (`com.gameflix.auth`)

| Type | Shape |
|---|---|
| `CatalogClient` (`@Component`) | Constructor `CatalogClient(@Value("${gameflix.catalog.base-url}") String catalogBaseUrl)`; 2 s connect, 5 s read. `void deleteProfileLibrary(String accessToken, Long profileId)`: `DELETE /api/v1/profiles/{profileId}/library` with `Authorization: Bearer <accessToken>`, plus `X-Correlation-Id` and `X-Forwarded-For` taken from the current request's attributes (set by `CorrelationIdFilter`) when present. Any failure → `CatalogUnavailableException`. |
| `CatalogUnavailableException` | `RuntimeException`; `GlobalExceptionHandler` → 503 `{"message":"Profiles cannot be deleted right now. Please try again later."}`. |
| `ProfileService` | constructor gains `CatalogClient catalogClient` as the last parameter. `delete(Long accountId, Long callerId, String callerRole, Long profileId, String accessToken)`: after the own-account, exists and not-last checks, calls `catalogClient.deleteProfileLibrary(accessToken, profileId)` first; if that throws, nothing is deleted (no token clearing, no audit). |
| `ProfileController.delete` | passes `jwt.getTokenValue()`. |
| Properties / Compose | `gameflix.catalog.base-url=${CATALOG_BASE_URL:http://localhost:8082}` (commented); `compose.yaml` auth-service gets `CATALOG_BASE_URL: http://catalog-service:8082`, no `depends_on` on Catalog. |

## Contract: web-frontend (`com.gameflix.web`)

| Type | Shape |
|---|---|
| dto | `record PlayedGame(Long gameId, String title, String coverImage, Instant lastPlayedAt, int playCount, boolean available)`. |
| `CatalogClient` | `List<PlayedGame> listHistory(String token)`; `List<GameSummary> popularGames()` (no token). |
| `HistoryPageController` (`@Controller`) | Constructor `HistoryPageController(CatalogClient catalogClient, TokenCookie tokenCookie, ProfileCheck profileCheck)`. `String history(HttpServletRequest request, Model model)`: no token → `redirect:/login`; no profile → `redirect:/profiles`; else view `history`, model `history`. |
| `history.html` | "History" heading; each game with cover, title (link when available), "Last played {date}", "Played {n} times"; unavailable ones with "No longer available" (cover greyed only); empty state "Nothing played yet."; landmarks, no JavaScript. |
| Catalog home | when the page has no games: model `popular` = `catalogClient.popularGames()` (any `RestClientException` → empty list), shown under the existing no-results state as "Popular on GameFlix" with links to the games. |
| Navigation | "History" link to `/history` when signed in. |

## Acceptance criteria
| # | Criterion | Traces to |
|---|---|---|
| AC-1 | First play → row with count 1; repeat → count 2 and new `lastPlayedAt`; list newest first; a game past its license stays with `available` false; no profile → 409. | Behavior 1–2, 7; Done 2 |
| AC-2 | Popular: by total plays then newest release, at most 4; with no history the 4 newest visible games; hidden games never listed; public. | Behavior 3; Done 2 |
| AC-3 | Library delete removes favorites and history only where `user_id` = the token's user and the profile matches; another account's token deletes nothing; 204. | Behavior 4; Done 3 |
| AC-4 | Auth's profile delete calls Catalog first with the user's token; a Catalog failure → 503 and the profile, its tokens and the audit log are unchanged. | Behavior 5; Done 4 |
| AC-5 | `/history` (needs a profile) and "Popular on GameFlix" on the no-results page; "History" in the navigation. | Behavior 6; Done 5 |
| AC-6 | `flow-check.sh`: `/history` renders; `xyz` shows "Popular on GameFlix"; `scripts/verify.sh` passes. | Done 1, 6 |
