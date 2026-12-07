# Plan: 14-play-history

| Step | What | Files |
|---|---|---|
| 1 | V5 `play_history`; `PlayHistory`, repository (totals, scoped delete); `FavoriteRepository.deleteByUserAndProfile`; `PlayHistoryService`, `PlayHistoryController`; `GameController` `/games/popular`. | catalog |
| 2 | Auth `CatalogClient`, `CatalogUnavailableException` (503); `ProfileService.delete` asks Catalog first; property; Compose `CATALOG_BASE_URL`. | auth, compose |
| 3 | Web `PlayedGame`, `CatalogClient.listHistory/popularGames`, `HistoryPageController`, `history.html`, "Popular on GameFlix", "History" link. | web |
| 4 | Flow check, records. | scripts, records |
