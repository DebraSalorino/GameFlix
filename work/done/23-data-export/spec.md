# Spec: 23-data-export

SPEC-R2 3.1 (`data_export`), 3.2 (audit), 4.6, 6.x (`GET /api/v1/me/export`, Catalog), 7.9 (same,
Subscription), 8.2 (`POST /account/export`); REQ-DAT-001 to 003, 005 to 007. Every criterion traces
to `idea.md`.

## Contract: catalog-service (`com.gameflix.catalog`)

| Type | Shape |
|---|---|
| `FavoriteRepository` | adds `List<Favorite> findByUserIdOrderByCreatedAtDesc(Long userId)`. |
| `PlayHistoryRepository` | adds `List<PlayHistory> findByUserIdOrderByLastPlayedAtDesc(Long userId)`. |
| dto | `ExportFavorite(Long profileId, Long gameId, Instant createdAt)`; `ExportPlay(Long profileId, Long gameId, Instant firstPlayedAt, Instant lastPlayedAt, int playCount)`; `CatalogExportResponse(List<ExportFavorite> favorites, List<ExportPlay> playHistory)`. |
| `CatalogExportService` (`@Service`) | Constructor `CatalogExportService(FavoriteRepository favoriteRepository, PlayHistoryRepository playHistoryRepository)`. `CatalogExportResponse exportFor(CurrentUser user)`: every profile of `user.userId()` (no profile needs to be selected), only that user's rows. |
| `CatalogExportController` | `GET /api/v1/me/export` → 200 (any signed-in USER or ADMIN token; none → 401). |

## Contract: subscription-service (`com.gameflix.subscription`)

| Type | Shape |
|---|---|
| `SubscriptionRepository` | adds `List<Subscription> findByUserIdOrderByIdDesc(Long userId)`. |
| `PlaySessionRepository` | adds `List<PlaySession> findByUserIdOrderByStartedAtDesc(Long userId)`. |
| dto | `ExportSubscription(Long subscriptionId, String planName, String billingInterval, String status, String currency, Instant createdAt, Instant periodEnd, Instant canceledAt)`; `ExportSession(Long sessionId, Long gameId, String gameTitle, Long profileId, String device, Instant startedAt, Instant lastSeenAt, Instant endedAt)`; `SubscriptionExportResponse(List<ExportSubscription> subscriptions, List<InvoiceResponse> invoices, List<ExportSession> sessions)`. |
| `SubscriptionExportService` (`@Service`) | Constructor `SubscriptionExportService(SubscriptionRepository subscriptionRepository, InvoiceRepository invoiceRepository, PlaySessionRepository playSessionRepository)`. `SubscriptionExportResponse exportFor(CurrentUser user)`: every subscription (all states), invoice and session (ended ones too) of `user.userId()` only, newest first. |
| `SubscriptionExportController` | `GET /api/v1/me/export` → 200 (USER or ADMIN token; none → 401). |

## Contract: auth-service (`com.gameflix.auth`)

| Type | Shape |
|---|---|
| `V9__data_export.sql` | Table `data_export`: `id` bigint PK auto, `user_id` bigint NOT NULL FK → `users`, `token_hash` char(64) NOT NULL UNIQUE, `payload` LONGTEXT NOT NULL, `created_at`, `expires_at` datetime(6) NOT NULL, `used_at` datetime(6) NULL. |
| `DataExport` (entity) | `DataExport(Long userId, String tokenHash, String payload, Instant createdAt, Instant expiresAt)`; getters; `void markUsed(Instant when)`. |
| `DataExportRepository` | `JpaRepository<DataExport, Long>`; `Optional<DataExport> findWithLockByTokenHash(String tokenHash)` (`@Lock(PESSIMISTIC_WRITE)`, so two downloads at once cannot both succeed). |
| `ExportUnavailableException` | `RuntimeException`; `GlobalExceptionHandler` → 503 `{"message":"Your data cannot be collected right now. Please try again later."}`. |
| `CatalogClient` | adds `Map<String, Object> exportMyData(String accessToken)` (`GET /api/v1/me/export`, the user's own token, correlation headers forwarded); any `RestClientException` → `ExportUnavailableException`. |
| `SubscriptionClient` (`@Component`, new) | Constructor `SubscriptionClient(@Value("${gameflix.subscription.base-url}") String subscriptionBaseUrl)` plus a package-private `(String, RestClient.Builder)` for tests, as `CatalogClient`. `Map<String, Object> exportMyData(String accessToken)` (same rules). Property `gameflix.subscription.base-url` (env `SUBSCRIPTION_BASE_URL`, Compose `http://subscription-service:8083`, default `http://localhost:8083`). |
| dto | `ExportCreatedResponse(Long exportId, String downloadToken, Instant expiresAt)`. |
| `DataExportService` (`@Service`) | Constructor `DataExportService(UserRepository userRepository, ProfileRepository profileRepository, DataExportRepository dataExportRepository, CatalogClient catalogClient, SubscriptionClient subscriptionClient, AuditService auditService, JsonMapper jsonMapper, Clock clock)`. `ExportCreatedResponse createExport(Long userId, String accessToken)`: collects `account` {userId, username, email, region, role, createdAt} (never the password hash, version or lock fields), `profiles` [{profileId, name, avatarId, createdAt}], `consent` {marketingConsent, grantedAt, policyVersion, withdrawnAt}, `catalog` (Catalog's answer), `subscription` (Subscription's answer); a failed call → `ExportUnavailableException` and nothing stored; stores the JSON text with the SHA-256 hex of a new token (32 `SecureRandom` bytes, Base64URL without padding, 43 characters), expiry now + 7 days; audit `EXPORT_REQUESTED` (actor the user, resource `DATA_EXPORT` / its id). `String download(String rawToken)` (`@Transactional`): unknown hash, `usedAt` set, or `expiresAt` not after now → `RequestRefusedException` 410 "This download link has expired or was already used"; else marks used, audits `EXPORT_DOWNLOADED` (actor the export's user, role USER) and returns the payload. |
| `DataExportController` | `POST /api/v1/users/me/exports` (token; the user is the token's subject) → 201 `ExportCreatedResponse`; `GET /api/v1/exports/{downloadToken}` (public; `SecurityConfig` permits GET `/api/v1/exports/**`) → 200 `application/json` with `Content-Disposition: attachment; filename="gameflix-export.json"`; 410. |

## Contract: web-frontend (`com.gameflix.web`)

| Type | Shape |
|---|---|
| dto | `ExportLink(Long exportId, String downloadToken, Instant expiresAt)`. |
| `AuthClient` | `ExportLink requestExport(String token)`; `byte[] downloadExport(String downloadToken)` (410 → `HttpClientErrorException.Gone`). |
| `DataExportPageController` (`@Controller`) | Constructor `DataExportPageController(AuthClient authClient, TokenCookie tokenCookie)`. `POST /account/export` (signed in, else `redirect:/login`) → template `account-export` with `link` ("/exports/{downloadToken}") and `expiresAt`. `GET /exports/{downloadToken}` (no sign-in needed) → the bytes with `Content-Type: application/json` and `Content-Disposition: attachment; filename="gameflix-export.json"`; on 410 → template `export-gone` with status 410 and "This download link has expired or was already used". |
| Templates | `account.html` gains a "Your data" section with a POST form to `/account/export` and a "Download my data" button; `account-export.html` shows the link, its expiry date (UTC) and "This link works once."; `export-gone.html`. Landmarks, no JavaScript. |

## Acceptance criteria
| # | Criterion | Traces to |
|---|---|---|
| AC-1 | Catalog and Subscription `me/export` return only the caller's rows (every profile, every state). | Done 4 |
| AC-2 | Auth builds a document with exactly the keys `account`, `profiles`, `consent`, `catalog`, `subscription`; the serialized document contains no `password` field; a failed Catalog or Subscription call stores nothing (503). | Behavior; Done 2, 3 |
| AC-3 | Only the token's SHA-256 hash is stored; the token is 43 characters; expiry 7 days ahead; audit `EXPORT_REQUESTED`. | Behavior |
| AC-4 | Download: 200 once with the attachment header and audit `EXPORT_DOWNLOADED`; again → 410 with the message; expired (8 days) → 410; unknown → 410. | Behavior; Done 2, 5 |
| AC-5 | The account page offers "Download my data"; `/account/export` shows the link once with its expiry and "This link works once."; `/exports/{token}` downloads through the web tier. | Behavior |
| AC-6 | `flow-check.sh`: request an export through the page, download it once (JSON with `account`), the second download is 410; `scripts/verify.sh` passes. | Done 1, 6 |
