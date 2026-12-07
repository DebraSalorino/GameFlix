# Spec: 21-admin-accounts

SPEC-R2 4.7, 7.9, 8.3; REQ-ADM-004 to 006, 017 to 023; rules E-7, E-1 (services do not call each
other for this; the frontend combines the answers). Every criterion traces to `idea.md`.

## Contract: auth-service (`com.gameflix.auth`)

| Type | Shape |
|---|---|
| `RequestRefusedException` | `RuntimeException` with `RequestRefusedException(HttpStatus status, String message)` and `getStatus()`; `GlobalExceptionHandler` → that status with `{"message"}` (`ErrorResponse`). |
| `User` | adds `void changeRegion(String region)` and `void unlock()` (lockedUntil null, failedLoginCount 0, failedLoginWindowStart null). |
| `UserRepository` | adds `List<User> findTop20ByUsernameContainingOrEmailContainingOrderByIdAsc(String username, String email)`. |
| dto | `AdminAccountResponse(Long userId, String username, String email, String region, String role, String status, long profileCount, Instant lockedUntil, Instant createdAt)`; `status` is `"LOCKED"` while `lockedUntil` is after now, else `"ACTIVE"`. `RegionChangeRequest(@NotNull @Pattern(regexp = "US\|EU\|UK", message = "must be US, EU or UK") String region)`. |
| `AdminAccountService` (`@Service`) | Constructor `AdminAccountService(UserRepository userRepository, ProfileRepository profileRepository, AuditService auditService, Clock clock)`. `List<AdminAccountResponse> search(String query)`: query trimmed; null or under 2 characters → 400 "Enter at least 2 characters"; up to 20, oldest account first. `AdminAccountResponse getAccount(Long userId)`: 404 "Account not found". `AdminAccountResponse changeRegion(Long adminId, Long userId, String region)` (`@Transactional`): 404; audit `ACCOUNT_REGION_CHANGED`, resource `USER` / userId, before `{"region": old}`, after `{"region": new}` (no row and no change when equal). `void unlock(Long adminId, Long userId)` (`@Transactional`): 404; clears the lock and the failure count; audit `ACCOUNT_UNLOCKED`, before `{"lockedUntil", "failedLoginCount"}` (lockedUntil as text or null), after `{"lockedUntil": null, "failedLoginCount": 0}`. Actor `new AuditActor(adminId, "ADMIN")`. |
| `AdminAccountController` (`@RestController`, `/api/v1/admin/accounts`) | `GET ?query=` → 200 array; `GET /{userId}` → 200; `PUT /{userId}/region` → 200 the account; `POST /{userId}/unlock` → 204. The admin's id is the token's subject. ADMIN only (E-7: USER 403, none 401). |

The region is put into tokens from the stored user at sign-in and at refresh, so a change applies
to the next token issued (SPEC-R2 4.7).

## Contract: subscription-service (`com.gameflix.subscription`)

| Type | Shape |
|---|---|
| `EntitlementOverrideRepository` | adds `List<EntitlementOverride> findByUserIdOrderByCreatedAtDescIdDesc(Long userId)`. |
| dto | `OverrideRequest(@NotNull Long userId, @NotNull Long gameId, @NotBlank @Size(min = 5, max = 200) String reason, @NotNull Instant expiresAt)`; `OverrideResponse(Long overrideId, Long userId, Long gameId, String reason, Instant expiresAt, Long createdBy, Instant createdAt)`; `AdminSubscriptionView(CurrentSubscriptionResponse subscription, List<InvoiceResponse> invoices, List<ActiveSessionResponse> sessions, List<OverrideResponse> overrides)` (`subscription` null when there is none). |
| `AdminSubscriptionService` (`@Service`) | Constructor `AdminSubscriptionService(SubscriptionService subscriptionService, EntitlementService entitlementService, EntitlementOverrideRepository overrideRepository, AuditService auditService, Clock clock)`. `AdminSubscriptionView getAccountView(Long userId)` (reuses the user-facing methods with a `CurrentUser(userId, "USER", null, null)`; a 404 "No active subscription" becomes `subscription` null). `CurrentSubscriptionResponse cancel(CurrentUser admin, Long userId)` (`@Transactional`): the rule of section 7.3 (409 "Only an active subscription can be canceled"); audit `SUBSCRIPTION_CANCELED`, resource `SUBSCRIPTION` / its id, before `{"status":"ACTIVE"}`, after `{"status":"CANCELED"}`. `OverrideResponse createOverride(CurrentUser admin, OverrideRequest request)` (`@Transactional`): `expiresAt` not after now → 400 "The override must expire in the future"; saved with `createdBy` = admin's id; audit `OVERRIDE_CREATED`, resource `OVERRIDE` / its id, after `{"userId","gameId","reason","expiresAt"}`. `List<OverrideResponse> listOverrides(Long userId)` newest first. Actor `new AuditActor(admin.userId(), admin.role())`. |
| `AdminSubscriptionController` (`@RestController`, `/api/v1/admin`) | `GET /accounts/{userId}/subscription` → 200 view; `POST /accounts/{userId}/subscription/cancel` → 200; `POST /overrides` → 201; `GET /overrides?userId=` → 200. `PUT /accounts/{userId}/subscription` → 405 `{"message":"Subscriptions cannot be edited. No price, payment outcome or billing date can be changed."}` (REQ-ADM-023; changes nothing). ADMIN only (E-7). |

## Contract: web-frontend (`com.gameflix.web`)

| Type | Shape |
|---|---|
| dto | `AdminAccount(Long userId, String username, String email, String region, String role, String status, long profileCount, Instant lockedUntil, Instant createdAt)`; `AccountOverride(Long overrideId, Long userId, Long gameId, String reason, Instant expiresAt, Long createdBy, Instant createdAt)`; `AdminSubscriptionView(CurrentSubscription subscription, List<Invoice> invoices, List<ActiveSession> sessions, List<AccountOverride> overrides)`. |
| `AuthClient` | `List<AdminAccount> adminSearchAccounts(String token, String query)`; `AdminAccount adminGetAccount(String token, Long userId)`; `void adminChangeRegion(String token, Long userId, String region)`; `void adminUnlock(String token, Long userId)`. |
| `SubscriptionClient` | `AdminSubscriptionView adminAccountView(String token, Long userId)`; `void adminCancelSubscription(String token, Long userId)`; `void adminCreateOverride(String token, Long userId, Long gameId, String reason, Instant expiresAt)`. |
| `AdminAccountPageController` (`@Controller`) | Constructor `AdminAccountPageController(AuthClient authClient, SubscriptionClient subscriptionClient, TokenCookie tokenCookie)`. Behind `AdminInterceptor` (run 20). `GET /admin/accounts` (`query` optional) → `admin/accounts` with `query`, `accounts` (empty without a query), `queryError` (the 400 message); `GET /admin/accounts/{userId}` → `admin/account` with `account`, `view` (null when Subscription cannot be reached, then `subscriptionUnavailable` true); `POST /admin/accounts/{userId}/region` (`region`) → `redirect:/admin/accounts/{userId}?regionChanged` (400 → `?regionError`); `POST /admin/accounts/{userId}/unlock` → `?unlocked`; `POST /admin/accounts/{userId}/cancel` (`confirm` = "yes" required, else `?cancelNeedsConfirm`) → `?canceled` (409 → `?cancelError`); `POST /admin/accounts/{userId}/overrides` (`gameId`, `reason`, `expiresAt` as `yyyy-MM-dd'T'HH:mm` UTC) → `?overrideCreated` (400 or a malformed field → `?overrideError`). |
| Templates | `admin/accounts.html` (labelled search field, results table: username linking to `/admin/accounts/{id}`, email, region, status); `admin/account.html` (account details; region form with a labelled select; Unlock button when LOCKED; subscription and payment state read-only; invoices; active sessions; overrides; "Cancel subscription" with a confirmation box when ACTIVE; "Create override" form with labelled game id, reason and expiry (UTC) inputs; the notice "Subscription details are not available right now." when Subscription is unreachable). `admin/index.html` links to `/admin/accounts`. Landmarks, no JavaScript. |

## Acceptance criteria
| # | Criterion | Traces to |
|---|---|---|
| AC-1 | Auth: search (2+ characters, up to 20, fields as above; 1 character → 400); get one (404); region change (400 for XX; audited; a later token carries it); unlock clears lock and count (audited). | Behavior; Done 2, 5 |
| AC-2 | Subscription: account view (subscription or null, invoices, sessions, overrides); admin cancel (409 when not ACTIVE; audited); override created (201, audited) and listed; reason under 5, missing or past `expiresAt` → 400. | Behavior; Done 3, 5 |
| AC-3 | Every new endpoint in both services: USER token 403. `PUT /api/v1/admin/accounts/1/subscription` refused (405), nothing changed. | Done 4 |
| AC-4 | `/admin/accounts` is the 404 page for a USER; for an ADMIN it searches and shows the account page combining both services; with Subscription unreachable the page still shows the Auth data and the notice. | Behavior; Constraints |
| AC-5 | `flow-check.sh`: as administrator, find a user without a plan, create an override for a tier-3 game, and that user plays it; the expiry shown on the account page is the UTC moment typed. `scripts/verify.sh` passes. | Done 1, 6; run 19 review item 8 |
