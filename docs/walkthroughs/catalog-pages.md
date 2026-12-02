# Walkthrough: the catalog pages in the browser (M-03, frontend)

SPEC: docs/SPEC.md section 8. The Catalog endpoints they call are traced in `browse-catalog.md`.

## `GET /?genre=Puzzle&region=EU`

| Step | File · method | What happens |
|---|---|---|
| 1 | `ServiceErrorHandler.signedIn` (`@ModelAttribute`) | Before every page: puts `signedIn` (is the `gf_token` cookie there?) into the model for the navigation bar. |
| 2 | `CatalogPageController.home` | Receives `q`, `genre`, `tier`, `region`, `page` (all optional). |
| 3 | `CatalogClient.searchGames` | `RestClient` GET `{CATALOG_BASE_URL}/api/v1/games?genre=Puzzle&region=EU` — only filters with a value are added (`buildSearchUri`), because Catalog refuses an empty `region`. |
| 4 | `CatalogClient.listGenres` | GET `/api/v1/genres` for the genre drop-down. |
| 5 | `CatalogPageController.home` | Builds the list of active filters (the tier filter reads "Available at tier N", D-64) (for the empty state) and the previous/next page URLs that keep the filters (`pageUrl`, `UriComponentsBuilder` encodes them). |
| 6 | `templates/index.html` | Renders the search form (labels tied to inputs), the grid (cover, title link, tier, genres, "Leaving soon" badge), or the empty state "No games matched" + active filters + "Clear filters", and the pagination. `th:text` escapes all text. |

If Catalog is down, `RestClient` throws `ResourceAccessException` → `ServiceErrorHandler.handleServiceDown`
→ `error.html` with status 503.

## `GET /games/5`

| Step | File · method | What happens |
|---|---|---|
| 1 | `CatalogClient.getGame` | GET `/api/v1/games/5`. A missing or hidden game → 404 → `ServiceErrorHandler.handleNotFound` → error page "We could not find that page." |
| 2 | `TokenCookie.read` | Token or null. |
| 3 | `SubscriptionClient.listPlans(token)` | Plan names, so the page can say "included with Premium" (`planNameForTier`: cheapest plan whose tier reaches the game's). |
| 4 | `CatalogPageController.gameDetail` | Chooses `viewerState`: no token → `signedOut`; `SubscriptionClient.currentSubscription` empty (the 404 is turned into `Optional.empty()`) → `noPlan`; plan tier ≥ game tier → `included`; otherwise `upgrade`. |
| 5 | `templates/game.html` | Shows one of four boxes: Register; Subscribe; "Included in your plan" + Play (a POST form to `/play/5`); "Upgrade to {plan} to play" + link to plans. |

Tests: `CatalogPageControllerTest` (one per viewer state). Evidence: `docs/evidence/phase-4.txt`.
