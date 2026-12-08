# Spec: 24-account-deletion

SPEC-R2 3.5 (service token, D-71), 3.6 (jobs), 4.1 (`users` columns), 4.6, 6.x and 7.9 (internal
delete), 8.2 (pages); REQ-DAT-008 to 010, 012 to 015. Every criterion traces to `idea.md`.

## Contract: catalog-service (`com.gameflix.catalog`)

| Type | Shape |
|---|---|
| `FavoriteRepository`, `PlayHistoryRepository` | each adds `int deleteByUser(Long userId)` (`@Modifying @Query` delete where userId = :userId, like the existing `deleteByUserAndProfile`). |
| `UserDataService` (`@Service`) | Constructor `UserDataService(FavoriteRepository favoriteRepository, PlayHistoryRepository playHistoryRepository, AuditService auditService)`. `void deleteUserData(Long userId)` (`@Transactional`): deletes that user's favorites and play history only; audit `USER_DATA_DELETED`, actor `AuditActor(null, "SERVICE")`, resource `USER` / userId, after `{"favorites": n, "playHistory": m}`. |
| `InternalUserDataController` | `DELETE /api/v1/internal/users/{userId}/data` → 204. Role SERVICE only (the existing `/api/v1/internal/**` rule): USER and ADMIN 403, none 401. |

## Contract: subscription-service (`com.gameflix.subscription`)

| Type | Shape |
|---|---|
| `PlaySessionRepository`, `EntitlementOverrideRepository` | each adds `int deleteByUser(Long userId)` (`@Modifying @Query`). |
| `UserDataService` (`@Service`) | Constructor `UserDataService(PlaySessionRepository playSessionRepository, EntitlementOverrideRepository overrideRepository, AuditService auditService)`. `void deleteUserData(Long userId)` (`@Transactional`): deletes that user's play sessions and overrides; subscriptions and invoices stay (REQ-DAT-015); audit `USER_DATA_DELETED` as in Catalog with `{"sessions": n, "overrides": m}`. |
| `InternalUserDataController` | as in Catalog. |

## Contract: auth-service (`com.gameflix.auth`)

| Type | Shape |
|---|---|
| `V10__account_deletion.sql` | `users` gains `status` varchar(20) NOT NULL DEFAULT 'ACTIVE', `deletion_requested_at` datetime(6) NULL, `recovery_code_hash` char(64) NULL. |
| `AccountStatus` | enum `ACTIVE`, `PENDING_DELETION`, `ANONYMIZED` (stored as text). |
| `User` | adds `AccountStatus getStatus()`, `Instant getDeletionRequestedAt()`, `String getRecoveryCodeHash()`, `void requestDeletion(Instant when, String recoveryCodeHash)`, `void restore()` (ACTIVE, both fields null), `void anonymize(String unusablePasswordHash)` (username `deleted-{id}`, email null, the given hash, consent fields null, recovery fields null, status ANONYMIZED, lock fields cleared). |
| `UserRepository` | adds `List<User> findByStatusAndDeletionRequestedAtLessThanEqual(AccountStatus status, Instant moment)`. |
| `ProfileRepository`, `RefreshTokenRepository`, `DataExportRepository` | each adds `void deleteByUserId(Long userId)` (derived delete). |
| Sign-in | `AuthService.login`, `legacyLogin` and `refresh`: an account whose status is not ACTIVE gets the generic `InvalidCredentialsException` / `RefreshRejectedException`, after the one bcrypt check (no timing difference). |
| `DeletionUnavailableException` | `RuntimeException`; `GlobalExceptionHandler` → 503 `{"message":"Your account cannot be deleted right now. Please try again later."}` (fixed text). |
| `SubscriptionClient` | adds `void endAllSessions(String accessToken)` (`DELETE /api/v1/sessions`) and `void deleteUserData(String serviceToken, Long userId)` (`DELETE /api/v1/internal/users/{userId}/data`); any `RestClientException` → `DeletionUnavailableException`. The subscription check reuses `exportMyData` (its `subscriptions` list holds every status). |
| `CatalogClient` | adds `void deleteUserData(String serviceToken, Long userId)` (same rules). |
| dto | `DeletionRequest(@NotBlank String password, @NotBlank String confirmUsername)`; `DeletionResponse(String recoveryCode, Instant recoverableUntil)`; `RecoveryRequest(@NotBlank String username, @NotBlank String recoveryCode)`. |
| `AccountDeletionService` (`@Service`) | Constructor `AccountDeletionService(UserRepository userRepository, ProfileRepository profileRepository, RefreshTokenRepository refreshTokenRepository, DataExportRepository dataExportRepository, RefreshTokenService refreshTokenService, CatalogClient catalogClient, SubscriptionClient subscriptionClient, TokenService tokenService, AuditService auditService, PasswordEncoder passwordEncoder, TransactionTemplate transactionTemplate, Clock clock, @Value("${gameflix.deletion.recovery-days:14}") int recoveryDays)`. `DeletionResponse requestDeletion(Long userId, String accessToken, DeletionRequest request)` (`@Transactional`): wrong password → `RequestRefusedException` 400 "Password is incorrect"; `confirmUsername` not equal to the username → 400 "The username does not match"; any subscription with status ACTIVE, GRACE, PAST_DUE or PENDING (from `subscriptionClient.exportMyData`) → 409 "Cancel your subscription before deleting your account"; Subscription unreachable (export or end-sessions call) → `DeletionUnavailableException` and nothing changed; then `endAllSessions`, `requestDeletion(now, hash)`, `refreshTokenService.revokeAllForUser`, audit `DELETION_REQUESTED`; the code is 20 characters from `ABCDEFGHJKMNPQRSTUVWXYZ23456789` in four groups of five joined by "-" (`SecureRandom`); only the SHA-256 hex of the code (upper-cased, hyphens removed) is stored; `recoverableUntil` = now + `recoveryDays`. `String recover(RecoveryRequest request)` (`@Transactional`): the account must exist, be PENDING_DELETION, `now` before `deletionRequestedAt + recoveryDays`, and the code's hash must match (case and hyphens ignored); anything else → 400 "That recovery code is not valid"; `restore()`, audit `DELETION_RECOVERED`; returns "Your account has been restored. Sign in to continue.". `int anonymizeDue(Instant now)`: for each PENDING_DELETION account with `deletionRequestedAt <= now - recoveryDays`: a service token (`tokenService.issueServiceToken(userId)`), `catalogClient.deleteUserData`, `subscriptionClient.deleteUserData`; if either throws, the account is skipped (logged without data) and tried next time; otherwise, inside `transactionTemplate.execute`, profiles, refresh tokens and exports deleted, `anonymize(passwordEncoder.encode(<32 random bytes as text>))`, audit `ACCOUNT_ANONYMIZED` (actor `AuditActor.system()`); returns how many were anonymized. |
| `AccountDeletionJob` (`@Component`) | `@Scheduled(fixedDelayString = "${gameflix.jobs.interval-seconds}", timeUnit = SECONDS)` → `anonymizeDue(clock.instant())`; an exception is logged (no data) and the job runs again next time. Property `gameflix.deletion.recovery-days=14`. |
| `AccountDeletionController` | `POST /api/v1/users/me/deletion` (token; the account is the token's subject, the token is forwarded) → 200 `DeletionResponse`; `POST /api/v1/account-recovery` (public; `SecurityConfig` permits it) → 200 `{"message"}`. |
| `AdminAccountService` | `status` in `AdminAccountResponse`: the stored status when it is not ACTIVE; for ACTIVE accounts LOCKED/ACTIVE as before. |
| `docs/adr/ADR-008-service-tokens.md` | Records D-71 (60-second SERVICE token, accepted only on `/api/v1/internal/**`). |

## Contract: web-frontend (`com.gameflix.web`)

| Type | Shape |
|---|---|
| dto | `DeletionResult(String recoveryCode, Instant recoverableUntil)`. |
| `AuthClient` | `DeletionResult requestDeletion(String token, String password, String confirmUsername)`; `void recoverAccount(String username, String recoveryCode)`. |
| `AccountDeletionPageController` (`@Controller`) | Constructor `AccountDeletionPageController(AuthClient authClient, TokenCookie tokenCookie)`. `GET /account/delete` (signed in, else `redirect:/login`) → `account-delete` (labelled `password` and `confirmUsername` inputs, a plain statement of what happens). `POST /account/delete` → on success the sign-in cookies are cleared and `account-deleted` shows the code, `recoverableUntil` (UTC) and "Save this code. It is the only way to restore your account within 14 days."; on 400 or 409 → `account-delete` again with `formError` (the service's message); 503 → the shared "try again later" page. `GET /account/recover` → `account-recover` (labelled `username` and `recoveryCode`); `POST /account/recover` → `redirect:/login?recovered`, on 400 the form again with "That recovery code is not valid". Both pages answer `Cache-Control: no-store`. |
| Templates | `account-delete.html`, `account-deleted.html`, `account-recover.html`; `account.html` links to `/account/delete`; `login.html` links to `/account/recover` and shows "Your account has been restored. Sign in to continue." for `?recovered`. Landmarks, no JavaScript. |

## Scripts and records
- `scripts/demo-time-travel.sh <username> deletion-due`: sets `deletion_requested_at` 15 days back for a PENDING_DELETION account (same safety checks as the other actions).
- `flow-check.sh` `check_account_deletion` (flow user, after its plan was canceled): delete, sign-in refused, recover with the code, sign-in works.

## Acceptance criteria
| # | Criterion | Traces to |
|---|---|---|
| AC-1 | Deletion request: each failure case (wrong password 400, wrong username 400, each blocking status 409, Subscription unreachable 503 with nothing changed); success → PENDING_DELETION, refresh tokens revoked, sessions ended, code shown once and only its hash stored, audit. | Behavior; Done 2, 5 |
| AC-2 | Sign-in and refresh refused (generic 401) while not ACTIVE; recovery inside 14 days restores, outside or with a wrong code → 400. | Behavior; Done 2, 4 |
| AC-3 | Anonymization after 14 days only when both services' internal deletes succeed; otherwise retried; the anonymized fields; invoices, subscriptions and audit rows kept. | Behavior; Done 2, 3 |
| AC-4 | Internal deletes remove only that user's rows and are 403 for USER and ADMIN tokens. | Done 3 |
| AC-5 | Pages: delete form, code shown once with the sentence, recovery page linked from login. | Behavior |
| AC-6 | `flow-check.sh` as above; `scripts/verify.sh` passes. | Done 1, 6 |
