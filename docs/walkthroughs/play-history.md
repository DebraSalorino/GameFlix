# Walkthrough: play history, popular games and the library delete (run 14)

SPEC-R2 4.4, 6.3, 6.5, 8.2; REQ-CAT-007, 008, 019; REQ-ACC-035; D-93.

## Recording and listing plays (Catalog)
| Step | File · method | What happens |
|---|---|---|
| 1 | `PlayHistoryController.recordPlay` | `POST /api/v1/play-history {"gameId":3}`; the caller is the token's `CurrentUser` (E-1). Subscription will call it after a session starts (run 18). |
| 2 | `PlayHistoryService.recordPlay` | No profile → 409. Unknown game → 404. Row (profile, game) exists → `PlayHistory.recordPlay(now)` (count + 1, last played = now); else a new row with count 1. |
| 3 | `PlayHistoryService.list` | This user's and profile's rows, most recently played first; `available` = `GameService.isVisible`. |
| 4 | web `HistoryPageController.history` | Needs a cookie and a selected profile (`ProfileCheck`); `history.html` shows "Last played …", "Played n times" and "No longer available". |

## "Popular on GameFlix"
`GameController.popular` (public) → `PlayHistoryService.popular`: total plays per game
(`PlayHistoryRepository.totalPlaysPerGame`), visible games sorted by those totals (ties: newest
release), first four via `GameService.toSummary`. The web home page asks for them only when a
search found nothing, and shows them under the no-results message.

## Deleting a profile
| Step | File · method | What happens |
|---|---|---|
| 1 | auth `ProfileController.delete` | Passes the user's own token. |
| 2 | auth `ProfileService.delete` | Own account, profile exists, not the last one (account row locked). |
| 3 | auth `CatalogClient.deleteProfileLibrary` | `DELETE /api/v1/profiles/41/library` with the user's token, `X-Correlation-Id` and `X-Forwarded-For`. Any failure → `CatalogUnavailableException` → 503; nothing is deleted. |
| 4 | catalog `PlayHistoryService.deleteLibrary` | In one transaction: favorites and history where `user_id` = the token's `sub` and `profile_id` = 41. |
| 5 | auth `ProfileService.delete` | Then clears the profile from refresh tokens, deletes it, audits `PROFILE_DELETED`. |

Tests: `PlayHistoryServiceTest`, `PlayHistoryControllerSecurityTest`, `PopularGamesJsonTest`,
`ProfileServiceTest`, `ProfileApiTests`, `HistoryPagesTest`, `HistoryPagesWebTest`,
`PopularOnHomeWebTest`; flow check `check_history_and_popular` and `check_profiles`.
