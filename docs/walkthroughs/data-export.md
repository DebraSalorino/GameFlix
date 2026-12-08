# Walkthrough: data export (run 23)

SPEC-R2 4.6, 8.2; REQ-DAT-001 to 003, 005 to 007; D-104.

## Requesting an export
| Step | File · method | What happens |
|---|---|---|
| 1 | web `account.html` → `DataExportPageController.requestExport` | "Download my data" posts to `/account/export`; the controller calls `AuthClient.requestExport` with the user's token. |
| 2 | Auth `DataExportController.requestExport` | The account is the token's subject; the token itself is forwarded. |
| 3 | `DataExportService.createExport` | Loads the user; asks `CatalogClient.exportMyData` and `SubscriptionClient.exportMyData` first (either failing → `ExportUnavailableException` → 503, nothing stored). Builds the document: `account` (field by field, never the hash), `profiles`, `consent`, `catalog`, `subscription`; writes it as JSON text. |
| 4 | Catalog `CatalogExportService.exportFor` / Subscription `SubscriptionExportService.exportFor` | Every query is by the token's user id: favorites and play history of every profile; every subscription, invoice and session. |
| 5 | `DataExportService.createExport` | 32 random bytes as Base64URL (43 characters); stores only `RefreshTokenService.hash(token)`, expiry now + 7 days; audit `EXPORT_REQUESTED`. Returns the raw token once. |
| 6 | web `account-export.html` | Shows `/exports/{token}`, its expiry (UTC) and "This link works once." |

## Downloading it
| Step | File · method | What happens |
|---|---|---|
| 1 | web `DataExportPageController.download` | No sign-in needed; calls `AuthClient.downloadExport`. |
| 2 | Auth `DataExportService.download` | Hashes the token; `findWithLockByTokenHash` locks the row; unknown, used or expired → 410 (one message for all). Otherwise `markUsed`, audit `EXPORT_DOWNLOADED`, return the JSON. |
| 3 | web | Sends the bytes as `gameflix-export.json` (attachment). A 410 shows `export-gone.html` with status 410. |

Tests: `DataExportServiceTest`, `DataExportApiTests` (real database: once 200, again 410),
`SubscriptionClientTest`, `CatalogClientExportTest`, `CatalogExportServiceTest`,
`SubscriptionExportServiceTest`, the two `*ExportControllerSecurityTest`, `DataExportPagesWebTest`;
flow check `check_data_export`.
