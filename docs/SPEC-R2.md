# SPEC-R2: GameFlix release 2 (the deferred features)

Author: Debra Salorino · HCDD 412 · Written 2026-12-03 · Final video due Tue Dec 8, 2026, 10:59 pm
This file adds to `docs/SPEC.md`. Where the two disagree, **this file wins** (section 2 lists
every rule it changes). Working rules are in `CLAUDE.md` and `docs/conventions.md`.

**Changed 2026-12-07 (D-79):** the build is organized as 28 one-pass runs. `work/backlog.md`
and `work/RUN-PROTOCOL.md` replace section 11 (phases) and section 15 (CLAUDE.md changes,
already applied). Each run's `idea.md` names the sections of this file it builds.
Sources, in priority order: the course assignment pages (SPEC.md section 1, unchanged), then
Debra's SRS v0.1, Microservices and Endpoints document, ERD description and user stories.

---

## 1. What this release is

**Debra's decision (D-65):** build every feature listed as deferred in
`docs/KNOWN_LIMITATIONS.md`, except the ones that need a system outside the application and its
database.

**Not built in this release (needs an outside system):**

| Left out | Needs | SRS |
|---|---|---|
| Email verification and every email the system would send (lock notice, password-change notice, payment-failure emails, export and deletion links by email) | A mail service | REQ-ACC-017 to 020, 024, 030; REQ-SUB-010, 024, 025; REQ-DAT-004, 011; REQ-AVL-003, 004 |
| Password reset (forgotten password) | A mail service | REQ-ACC-026 to 028 |
| Stripe payments and webhooks | Stripe keys and a public webhook address | REQ-SUB-017 to 019 |
| HTTPS, and the `Secure` cookie flag that depends on it | A reverse proxy and a certificate | REQ-SEC-010 |

Where an SRS requirement has an email or Stripe step inside it, this spec keeps the rest of the
requirement and replaces only that step (section 14, decisions D-67 and D-68).

**Also not in this release** (never on the deferred list; leave as they are): the `company`
table (TD-04), hero image, age ratings and trailer URL, Gitleaks, a JaCoCo coverage gate,
RabbitMQ.

**The release 1 demo must keep working.** Register, sign in, browse, subscribe and play are the
graded features (A-02). Section 11, phase R0, tags the working state before anything changes.

## 2. Rules in SPEC.md that this file changes

| SPEC.md | Was | Now |
|---|---|---|
| Section 2, "Not built now" | 26 deferred features | Only the four rows in section 1 above |
| Section 4, `ddl-auto=update` | Hibernate creates tables | Flyway creates tables; `ddl-auto=validate` (section 3.1) |
| Section 4, token claims | "Nothing else" | Adds the optional claim `profileId` and the header `kid` (section 3.3) |
| Section 4, "They never call Auth" | Stays true | Stays true. New: Auth may call Catalog and Subscription (section 3.5) |
| Section 6, tier | One fixed `tier_rank` per game | Tier schedule (section 6.1) |
| Section 6, search | Title contains `q` | Typo-tolerant and prefix matching, ordered by relevance (section 6.4) |
| Section 7, statuses | PENDING, ACTIVE, EXPIRED | Adds GRACE, PAST_DUE, CANCELED (section 7.1) |
| Section 7, sessions | No heartbeat | Heartbeat every 60 seconds (section 7.6) |
| Section 8, sign-in state | One cookie, no refresh | Access and refresh cookies (section 8.1) |
| Section 8, "no JavaScript" (implied) | None | One small script for the heartbeat (section 8.5) |
| Section 11, "Do not build any of it now" | Deferred | Build it, using rules E-1 to E-8 as the extension points they were written to be |
| CLAUDE.md | "No Flyway"; phases 0 to 6 | See section 15 |

Everything else in SPEC.md stays in force: sections 1, 3, 4 (other bullets), 9, and every rule
about error bodies, validation, records, logging, comments and tests.

## 3. Foundations (used by every later section)

### 3.1 Flyway (REQ-MNT-002, 003; repays TD-01)

- Add Flyway to the three API services, using Spring Boot 4.1.1's own Flyway starter and the
  MySQL Flyway module. Check the exact artifact names in the Boot 4.1.1 dependency list before
  adding them (CLAUDE.md stack rule).
- `V1__init.sql` in each service = that module's current `schema.sql`, unchanged in meaning.
- `spring.jpa.hibernate.ddl-auto=validate`. A schema that does not match the entities stops
  startup with an error (REQ-MNT-003).
- `spring.flyway.baseline-on-migrate=true`, `spring.flyway.baseline-version=1`, so a database
  that Hibernate already created is accepted as version 1 and only later migrations run.
- Every schema change in this release is a new numbered migration (`V2__...`, `V3__...`), one
  per phase per service. Never edit a migration after it is committed.
- Keep each module's `schema.sql` as documentation: regenerate it from the migrated database at
  the end of each phase.
- Seed data stays in each `DataSeeder` (Java), which runs after Flyway. (Since run 31, D-115,
  Catalog's `DataSeeder` reads its games from `seed/games.json`.)
- The auth integration tests run Flyway against `auth_test`.

### 3.2 Correlation id, source address and the audit log (REQ-ADM-024; REQ-CMP-009, 010)

- The frontend creates one `X-Correlation-Id` (a random UUID) per browser request and sends it,
  with `X-Forwarded-For` (the browser's address), on every call to a service. A service that
  receives no correlation id makes one. Auth forwards both headers when it calls another service.
- Each of the three services has its own table and class:

| `audit_log` column | Meaning |
|---|---|
| id, occurred_at | Key and time (UTC) |
| actor_user_id, actor_role | Who did it (`sub` and `role` from the token; null actor for a scheduled job, role `SYSTEM`) |
| action | For example `GAME_UPDATED`, `ACCOUNT_LOCKED` |
| resource_type, resource_id | For example `GAME`, `42` |
| outcome | `SUCCESS` or `DENIED` |
| source_ip, correlation_id | From the headers above |
| before_json, after_json | TEXT, nullable; the changed fields only. Never a password, hash or token |

- `AuditService.record(...)` is the only writer. **Append-only is enforced in code:** the
  repository interface declares no update or delete method, and every column is
  `updatable = false`. One test proves the repository offers no delete. (A database-level
  restriction is recorded as technical debt, D-73.)
- Audited actions: every administrator action in sections 4.7, 6.6 and 7.9; account locked;
  password changed; profile deleted; data export requested and downloaded; account deletion
  requested, recovered and anonymized; marketing consent granted and withdrawn; entitlement
  override created.
- `GET /api/v1/admin/audit?page=&size=` in each service: ADMIN only, newest first, 50 per page.

### 3.3 Signing-key ids (JWT security memo, recommendation 3)

- `.env` gains `JWT_KEY_ID` (default `k1`) and two optional values, `JWT_PREVIOUS_SECRET` and
  `JWT_PREVIOUS_KEY_ID` (both blank by default).
- Auth signs with `JWT_SECRET` and writes `JWT_KEY_ID` in the token header as `kid`.
- Catalog and Subscription accept a token whose `kid` names the current key or, when one is
  configured, the previous key. A token with no `kid` is checked with the current key. An
  unknown `kid` is 401. Implement this as one small `JwtDecoder` that reads the header and hands
  the token to one of two `NimbusJwtDecoder`s; signature, `exp` and `iss` are still validated.
- `docs/RUNBOOK.md` gains "Rotating the signing key": move the current secret and id to the
  PREVIOUS variables, set a new secret and id, restart all services, and remove the previous key
  after 15 minutes (the longest an access token lives).

### 3.4 Token claims after this release

`iss`, `sub`, `role` (`USER`, `ADMIN`, or `SERVICE` for section 3.5), `region`, `profileId`
(a number; present only when a profile is selected), `iat`, `exp`. Header: `alg`, `kid`.
Rule E-1 applies: each service reads claims in its one `CurrentUser` record, which gains
`profileId` (nullable). Catalog now needs a `CurrentUser` too (reverses D-39).

### 3.5 Calls between services

- Subscription calls Catalog (already true). **New:** Auth calls Catalog and Subscription, with
  base URLs from `CATALOG_BASE_URL` and `SUBSCRIPTION_BASE_URL`, 2-second connect and 5-second
  read timeouts. Do not add `depends_on` between Auth and the others; the calls happen at
  request time.
- When a user is present, the caller forwards the user's `Authorization` header.
- When no user is present (the anonymization job, section 4.6), Auth signs a **service token**:
  `role` = `SERVICE`, `sub` = the user id concerned, `exp` = 60 seconds. Catalog and
  Subscription restrict `/api/v1/internal/**` to role SERVICE, with one test each that a USER
  token and an ADMIN token both get 403. `// SECURITY:` comment: anyone holding the shared
  secret can mint this token, which is the trust model ADR-001 already accepts.

### 3.6 Scheduled jobs

- Jobs are allowed now (reverses D-08 and D-45). Each job class is thin: on a timer it calls one
  service method and passes `clock.instant()`. All rules live in the service method, which takes
  `now` as a parameter, so Mockito tests need no timer.
- `gameflix.jobs.enabled` (default true; false in tests) and
  `gameflix.jobs.interval-seconds` (default 60).
- A job that throws logs the error without the data and runs again next time.

## 4. auth-service

### 4.1 Schema (migration V2 and later)

| Table | Columns |
|---|---|
| `users` (added) | status VARCHAR(20) default `ACTIVE` (ACTIVE, PENDING_DELETION, ANONYMIZED); failed_login_count, failed_login_window_start, locked_until; marketing_consent_at, marketing_consent_policy_version, marketing_consent_withdrawn_at; deletion_requested_at, recovery_code_hash |
| `profile` | id, user_id (FK), name VARCHAR(30), avatar_id VARCHAR(20), created_at |
| `refresh_token` | id, user_id (FK), family_id (UUID text), token_hash (SHA-256 hex, unique), selected_profile_id (nullable), created_at, expires_at, used_at, revoked_at |
| `data_export` | id, user_id (FK), token_hash (unique), payload LONGTEXT, created_at, expires_at, used_at |
| `audit_log` | section 3.2 |

Migration V2 also inserts one profile, named after the username, for every existing user.

### 4.2 Lockout (REQ-ACC-023, 025)

- A failed password check for an existing account counts as a failure. If the window started
  more than 15 minutes ago, start a new window with count 1. At 10 failures inside one window,
  set `locked_until` = now + 30 minutes and reset the count.
- While `locked_until` is ahead, every password login for that account is refused, even with the
  right password. A successful login clears the count.
- The refusal is the same generic 401 as any failed login, on both `/api/auth/login` and the
  legacy `/login`, and still runs exactly one hash comparison (D-69).
- An account whose `status` is not ACTIVE gets the same generic 401.
- Properties: `gameflix.lockout.max-failures` (10), `gameflix.lockout.window-minutes` (15),
  `gameflix.lockout.minutes` (30).

### 4.3 Refresh tokens and password change (REQ-SEC-003 to 005; REQ-ACC-029, 031)

| Endpoint | Access | Behaviour | Returns |
|---|---|---|---|
| `POST /api/auth/login` (changed) | public | Also issues an opaque refresh token: 32 random bytes, Base64URL, lifetime 7 days, new `family_id`. Only its SHA-256 hash is stored. The access token carries `profileId` when the account has exactly one profile (REQ-ACC-040). | The existing body plus `refreshToken`, `refreshExpiresAt` |
| `POST /api/v1/auth/refresh` | public | Body `{"refreshToken"}`. Valid, unused, unrevoked, unexpired: mark it used, issue a new refresh token in the same family (copying `selected_profile_id`) and a new access token. **A token that was already used:** revoke every token in its family (REQ-SEC-005). | 200 same body as login; 401 `{"message":"Please sign in again"}` for anything else |
| `POST /api/v1/auth/logout` | public | Body `{"refreshToken"}`. Revokes that token's family. | 204 always |
| `PUT /api/v1/users/me/password` | token | Body `{"currentPassword","newPassword"}`. New password 12 to 64 characters. On success, revoke every refresh token of the user, so a new login is required. | 204; 400 `{"message":"Current password is incorrect"}`; 400 validation |

### 4.4 Profiles (REQ-ACC-032 to 040; Endpoints document, Auth)

Every account has at least one profile; registration (both contracts) creates one named after
the username. Avatars are preset ids `avatar-1` to `avatar-8`; default `avatar-1`.

| Endpoint | Access | Behaviour | Returns |
|---|---|---|---|
| `GET /api/v1/accounts/{accountId}/profiles` | that account, or ADMIN | | 200 array of profileId, name, avatarId; 403 `{"message":"This account belongs to another user"}` |
| `POST /api/v1/accounts/{accountId}/profiles` | that account | Body `{"name","avatarId"}`; name 1 to 30 characters after trimming | 201 the profile; 400 unknown avatar or bad name; 409 `{"message":"An account can have up to five profiles"}` |
| `PUT /api/v1/accounts/{accountId}/profiles/{profileId}` | that account | Renames or changes the avatar. Nothing is deleted (D-13 reading of REQ-ACC-034). | 200 the profile; 404 |
| `DELETE /api/v1/accounts/{accountId}/profiles/{profileId}` | that account | First asks Catalog to delete the profile's favorites and play history (section 6.5), then deletes the profile. If Catalog cannot be reached, nothing is deleted. | 204; 409 `{"message":"You cannot delete your last profile"}`; 503 |
| `POST /api/v1/accounts/{accountId}/profiles/{profileId}/select` | that account | Body `{"refreshToken"}`. Stores the profile on that refresh token and issues a new access token with `profileId`. | 200 `{"token","expiresIn"}`; 404; 401 for a bad refresh token |

`GET /api/users/me` adds `selectedProfileId` (from the token, may be null), `profileCount` and
`marketingConsent` (true or false).

### 4.5 Marketing consent (REQ-DAT-016 to 019; REQ-CMP-004 to 006)

- `POST /api/auth/register` accepts optional `marketingConsent` (default false). True records
  `marketing_consent_at` and policy version `2026-12`.
- `PUT /api/v1/users/me/marketing-consent`, body `{"granted":true|false}` → 200
  `{"granted","changedAt","policyVersion"}`. Withdrawal sets `marketing_consent_withdrawn_at`
  and takes effect at once.
- The system sends no marketing email, so REQ-DAT-019 holds by construction; say so in the
  class comment.

### 4.6 Data export and account deletion (REQ-DAT-001 to 015 without the email steps)

| Endpoint | Access | Behaviour | Returns |
|---|---|---|---|
| `POST /api/v1/users/me/exports` | token | Collects the account (no password hash), its profiles and consent record from Auth, and calls `GET /api/v1/me/export` on Catalog and Subscription. Stores one JSON document. Issues a single-use download token (32 random bytes, hash stored) that expires in 7 days. | 201 `{"exportId","downloadToken","expiresAt"}`; 503 if a service cannot be reached |
| `GET /api/v1/exports/{downloadToken}` | public (the token is the protection) | Returns the document as a download named `gameflix-export.json` and marks the token used. | 200; 410 `{"message":"This download link has expired or was already used"}` |
| `POST /api/v1/users/me/deletion` | token | Body `{"password","confirmUsername"}`. Checks the password and that `confirmUsername` equals the username. Asks Subscription for the current subscription: only none, CANCELED or EXPIRED may proceed (REQ-DAT-009). Then: status `PENDING_DELETION`, revoke all refresh tokens, ask Subscription to end all the user's sessions, and create a recovery code (shown once, hash stored). | 200 `{"recoveryCode","recoverableUntil"}`; 400 `{"message":"Password is incorrect"}`; 409 `{"message":"Cancel your subscription before deleting your account"}`; 503 |
| `POST /api/v1/account-recovery` | public | Body `{"username","recoveryCode"}`. Inside 14 days and matching: status back to ACTIVE. | 200 `{"message":"Your account has been restored. Sign in to continue."}`; 400 `{"message":"That recovery code is not valid"}` for anything else |

`AccountDeletionJob` (section 3.6) calls `AccountService.anonymizeDue(now)`: for each account
`PENDING_DELETION` for 14 days or more (`gameflix.deletion.recovery-days`), call
`DELETE /api/v1/internal/users/{userId}/data` on Catalog and Subscription with a service token;
only when both succeed, set username `deleted-{id}`, email null, a random unusable password
hash, delete its profiles, refresh tokens and exports, clear consent fields, and set status
`ANONYMIZED`. Audit rows and Subscription's invoices are kept (REQ-DAT-015).

An access token issued before deletion still works until it expires (at most 15 minutes),
because services check tokens themselves (ADR-001). Record this in `KNOWN_LIMITATIONS.md`.

### 4.7 Administration (REQ-ADM-001, 006, 018, 020)

Restrict `/api/v1/admin/**` to ADMIN in Auth's security, with the rule E-7 test.

| Endpoint | Behaviour | Returns |
|---|---|---|
| `GET /api/v1/admin/accounts?query=` | Username or email contains `query` (at least 2 characters), up to 20 results | 200 array of userId, username, email, region, role, status, profileCount, lockedUntil, createdAt |
| `GET /api/v1/admin/accounts/{userId}` | One account | 200 the same fields; 404 |
| `PUT /api/v1/admin/accounts/{userId}/region` | Body `{"region"}`. Applies to tokens issued from now on (next login or refresh). | 200; 400; 404 |
| `POST /api/v1/admin/accounts/{userId}/unlock` | Clears the lock and the failure count | 204; 404 |
| `GET /api/v1/admin/audit` | Section 3.2 | 200 |

## 5. Rate limiting (REQ-SEC-007 to 009)

The SRS places these limits in the web application, so they live in `web-frontend`.

- One class, `RateLimiter`: an in-memory map from a key to the times of recent attempts
  (sliding window), using the injected `Clock`. One method: `tryAcquire(key, limit, window)`.
- Login: 15 attempts per submitted email per 15 minutes, and 30 per source address per 15
  minutes. Registration: 3 per source address per hour.
- Over the limit: status 429 and a page saying "Too many attempts. Try again in {n} minutes."
  The service is not called.
- Properties with environment overrides, so checks and the demo can raise them:
  `RATE_LIMIT_LOGIN_PER_ACCOUNT` (15), `RATE_LIMIT_LOGIN_PER_IP` (30),
  `RATE_LIMIT_REGISTER_PER_IP` (3).
- Limits: counts are lost on restart and are per container; the services' own APIs are not
  limited. Record both in `KNOWN_LIMITATIONS.md`.

## 6. catalog-service

### 6.1 Tier schedule (REQ-CAT-003, 022; REQ-ADM-013 to 016)

- Table `tier_schedule`: id, game_id (FK), tier_rank (1 to 3), effective_from, created_at.
- Migration: create the table, insert one row per game from `game.tier_rank` with
  `effective_from` = `2000-01-01`, then drop `game.tier_rank`.
- **Current tier** = the entry with the latest `effective_from` that is not after now. Only
  `GameService.currentTierRank(game, now)` changes (rule E-2). A game with no effective entry is
  not visible.
- `GET /api/v1/games/{gameId}` adds `upcomingTierChange`: `{"tierRank","effectiveFrom"}` for the
  next future entry, or null.

### 6.2 Favorites (REQ-CAT-012, 013)

Table `favorite`: profile_id, game_id (composite key), user_id, created_at. All three endpoints
need a token with `profileId`; without one: 409 `{"message":"Choose a profile first"}`.

| Endpoint | Returns |
|---|---|
| `GET /api/v1/favorites` | 200 array of the summary fields plus `available` (false when the game is no longer visible), newest first |
| `PUT /api/v1/favorites/{gameId}` | 204 (repeating it changes nothing); 404 for a game that is not visible |
| `DELETE /api/v1/favorites/{gameId}` | 204 |

### 6.3 Play history (REQ-CAT-007, 008)

Table `play_history`: profile_id, game_id (composite key), user_id, first_played_at,
last_played_at, play_count.

| Endpoint | Access | Behaviour | Returns |
|---|---|---|---|
| `POST /api/v1/play-history` | token with `profileId` | Body `{"gameId"}`. Called by Subscription after a session starts. Creates the row or adds 1 to `play_count`. | 204 |
| `GET /api/v1/play-history` | token with `profileId` | Newest `last_played_at` first. A game past its `license_end` stays in the list with `available` false (REQ-CAT-007). | 200 array of gameId, title, coverImage, lastPlayedAt, playCount, available |
| `GET /api/v1/games/popular` | public | Up to 4 visible games by total `play_count`, then newest release | 200 array of summaries |

### 6.4 Search (REQ-CAT-015 to 017)

Search stays in Java inside `GameService` (D-36 stands; D-70). With a non-blank `q`, lower-case
the query and the title and split both into words on anything that is not a letter or digit.
Give each visible game the highest score that applies, drop score 0, and order by score, then
newest release:

| Score | Rule |
|---|---|
| 4 | The title starts with the whole query |
| 3 | The title contains the whole query |
| 2 | Every query word is the start of some title word (prefix matching) |
| 1 | Every query word matches some title word, by its start or within the allowed edit distance (0 for words of 1 to 3 letters, 1 for 4 to 7, 2 for 8 or more), and at least one needed the edit distance (typo tolerance) |

Below scores 4 and 3, each query word is matched on its own (D-113, run 29): a word reaches level
2 when it is the start of some title word, else level 1 when it is within its allowed edit distance
of some title word. A game matches when every query word matches some title word, and its score is
the lowest level any word needed. So "embr was" finds Ember Wastes Run with score 1 ("embr" is a
typo of "ember", "was" starts "wastes").

Edit distance is the standard Levenshtein count, written as one small commented method. With a
blank `q`, order stays newest release first (REQ-CAT-017). Filters apply before scoring.

### 6.5 Data endpoints for other services

| Endpoint | Access | Behaviour |
|---|---|---|
| `DELETE /api/v1/profiles/{profileId}/library` | token | Deletes favorites and play history where `user_id` = the token's `sub` and `profile_id` matches. 204 even when there was nothing. |
| `GET /api/v1/me/export` | token | 200 `{"favorites":[...],"playHistory":[...]}` for every profile of the user |
| `DELETE /api/v1/internal/users/{userId}/data` | SERVICE | Deletes that user's favorites and play history. 204. |

### 6.6 Administration (REQ-ADM-002, 003, 007 to 016)

All under `/api/v1/admin/`, already restricted to ADMIN (rule E-7). Every change is audited
with before and after values.

| Endpoint | Behaviour | Returns |
|---|---|---|
| `GET /api/v1/admin/games?page=&size=` | Every game in every status, newest first | 200 page of admin summaries (summary fields plus status, licenseStart, licenseEnd, currentTier) |
| `GET /api/v1/admin/games/{gameId}` | Full record with its tier schedule | 200; 404 |
| `POST /api/v1/admin/games` | Body: title, slug, shortDescription, longDescription, publisher, developer, releaseDate, coverImage, genres, permittedRegions, licenseStart, licenseEnd, initialTier. Status starts as DRAFT. Creates the first tier-schedule entry effective now. | 201; 400; 409 `{"message":"That slug is already in use"}` |
| `PUT /api/v1/admin/games/{gameId}` | Same fields except `initialTier`. `licenseEnd` must be after `licenseStart`. | 200; 400; 404 |
| `POST /api/v1/admin/games/{gameId}/status` | Body `{"status"}`: DRAFT, PUBLISHED or ARCHIVED | 200; 400; 404 |
| `POST /api/v1/admin/games/{gameId}/delist` | Sets `license_end` to now (REQ-ADM-010) | 200; 404 |
| `DELETE /api/v1/admin/games/{gameId}` | Never deletes (REQ-ADM-012) | 405 `{"message":"Games cannot be deleted. Archive the game instead."}` |
| `POST /api/v1/admin/games/{gameId}/tier-schedule` | Body `{"tierRank","effectiveFrom"}`; `effectiveFrom` must be in the future | 201; 400 |
| `PUT` and `DELETE /api/v1/admin/tier-schedule/{entryId}` | Allowed only while `effective_from` is still ahead | 200 or 204; 409 `{"message":"A tier change that has taken effect cannot be changed"}` |
| `GET /api/v1/admin/audit` | Section 3.2 | 200 |

## 7. subscription-service

### 7.1 Schema and statuses

| Table | Columns |
|---|---|
| `subscription` (added) | canceled_at, grace_started_at, payment_method_status VARCHAR(20) default `OK` (OK, FAILING) |
| `pending_plan_change` | subscription_id (primary key and FK, so at most one per subscription), new_plan_id (FK), effective_at, created_at |
| `invoice` | id, subscription_id (FK), user_id, kind (INITIAL, RENEWAL, UPGRADE), amount, currency_code, outcome (PAID, FAILED), created_at |
| `entitlement_override` | id, user_id, game_id, reason, expires_at, created_by, created_at |
| `play_session` (added) | profile_id, device VARCHAR(200), end_reason VARCHAR(30) |
| `audit_log` | section 3.2 |

Statuses (text, rule E-4): PENDING, ACTIVE, GRACE, PAST_DUE, CANCELED, EXPIRED. The existing
simulated checkout now also writes an `INITIAL` invoice.

**`grantsAccess(subscription, now)`** (rule E-3, REQ-ENT-002) is true when: status is ACTIVE or
CANCELED and now is before `period_end`; or status is GRACE and now is before
`grace_started_at` + 7 days. Otherwise false.

### 7.2 The current subscription

`GET /api/v1/subscriptions/current` returns the user's newest subscription whose status is
ACTIVE, GRACE, PAST_DUE, or CANCELED with `period_end` ahead. Body: the existing fields plus
`hasAccess`, `canceledAt`, `graceEndsAt`, `paymentMethodStatus`, and `pendingChange`
(`{"planName","effectiveAt"}` or null). 404 `{"message":"No active subscription"}` when none.
Checkout answers 409 `{"message":"You already have a subscription"}` while such a subscription
exists. After EXPIRED, checkout works again (REQ-SUB-033 without the Stripe customer).

`GET /api/v1/subscriptions/invoices` → 200 the user's invoices, newest first.

### 7.3 Cancellation (REQ-SUB-009, 029 to 032)

`POST /api/v1/subscriptions/current/cancel`: ACTIVE becomes CANCELED, `canceled_at` = now, any
pending plan change is removed. Access continues until `period_end`. No refund. 200 the current
subscription; 409 `{"message":"Only an active subscription can be canceled"}`.

### 7.4 Renewal, grace and recovery (REQ-SUB-020 to 023, 026 to 028, 031)

Payment stays simulated (D-02, D-68). Each subscription has a **simulated payment method** that
is `OK` or `FAILING`:
`PUT /api/v1/subscriptions/current/simulated-payment-method`, body `{"status"}` → 200.

`LifecycleJob` calls `SubscriptionService.processDue(now)`, which handles each subscription in
this order:

| # | When | Then |
|---|---|---|
| 1 | CANCELED and `period_end` has passed | EXPIRED |
| 2 | ACTIVE and `period_end` has passed | Apply the pending plan change, if any (section 7.5). Then renew at the plan's price: payment method OK → `RENEWAL` invoice PAID and `period_end` moves forward one interval. FAILING → `RENEWAL` invoice FAILED, status GRACE, `grace_started_at` = now. |
| 3 | GRACE and 7 days have passed since `grace_started_at` | PAST_DUE (access ends) |

`POST /api/v1/subscriptions/current/payment-recovery`, body `{"outcome":"PAID"|"DECLINED"}`,
for GRACE or PAST_DUE only (otherwise 409 `{"message":"This subscription has no payment to
recover"}`). PAID: `RENEWAL` invoice PAID, status ACTIVE, payment method OK, `period_end` moves
forward one interval from its old value, or from now if that would still be in the past.
DECLINED: `RENEWAL` invoice FAILED and nothing else changes. 200 the current subscription.

### 7.5 Plan changes (REQ-SUB-034 to 039)

| Endpoint | Behaviour | Returns |
|---|---|---|
| `GET /api/v1/subscriptions/current/upgrade-quote?planId=` | ACTIVE subscriptions only; the plan must have a higher tier | 200 `{"planId","planName","proratedAmount","currency"}`; 400 `{"message":"Choose a higher plan to upgrade"}`; 409 |
| `POST /api/v1/subscriptions/current/upgrade` | Body `{"planId","outcome"}`. PAID: `UPGRADE` invoice PAID, the plan changes now, `period_end` stays, any pending change is removed. DECLINED: `UPGRADE` invoice FAILED, nothing changes. | 200 the current subscription; or 200 `{"status":"DECLINED","message":"Your upgrade was not completed. Your plan has not changed."}` |
| `PUT /api/v1/subscriptions/current/pending-change` | Body `{"planId"}`; the plan must have a lower tier. Scheduled for `period_end`. Replaces any pending change. | 200 `{"planName","effectiveAt"}`; 400 `{"message":"Choose a lower plan to schedule a downgrade"}` |
| `DELETE /api/v1/subscriptions/current/pending-change` | Removes it | 204; 404 |

**Prorated amount** = (new price − old price) × (seconds from now to `period_end`) ÷ (seconds
in the current period), rounded half-up to 2 decimals, using the prices for the subscription's
own billing interval. The current period starts one interval before `period_end`.

### 7.6 Sessions, heartbeat and stale sessions (REQ-ACC-039; REQ-ENT-015 to 023)

- `POST /api/v1/sessions`: needs `profileId` in the token (409 `{"message":"Choose a profile
  first"}`). Body adds optional `device` (up to 200 characters). Stores `profile_id` and
  `device`. The 201 body adds `"heartbeatIntervalSeconds": 60`. After a grant, call Catalog's
  `POST /api/v1/play-history`; if that call fails, log it and still return 201.
- `POST /api/v1/sessions/{sessionId}/heartbeat`, owner only (rule E-6):

| Case | Result |
|---|---|
| The session is ended or stale | 409 `{"message":"This session has ended"}` |
| Conditions 1 to 4 of the access decision are checked again (not the session limit). One fails. | The session ends with `end_reason` = that reason code. 403 `{"reasonCode","message"}` |
| All four pass | `last_seen_at` = now. 200 `{"sessionId","lastSeenAt"}` |
| Catalog cannot be reached and no cached rules exist | 503; the session is left as it is |

- `LifecycleJob` also calls `SessionService.closeStale(now)`: every session with no `ended_at`
  and `last_seen_at` older than `gameflix.session.stale-seconds` gets `ended_at` = now and
  `end_reason` = `STALE` (REQ-ENT-018). The read-time rule from D-08 stays as the rule that
  counts sessions.
- End reasons: `USER_ENDED`, `STALE`, `ADMIN`, or a reason code.
- `GET /api/v1/sessions` adds profileId and device. `DELETE /api/v1/sessions` (no id) ends all
  of the caller's active sessions → 204 (used by account deletion).

### 7.7 Access-rules cache (REQ-ENT-025 to 027)

`CatalogClient` keeps each game's access rules in memory for at most
`gameflix.entitlement.cache-seconds` (default 60; 0 turns the cache off), timed with the
`Clock`. A fresh entry is used without calling Catalog. If Catalog cannot be reached and there
is no fresh entry: 503, and nothing is granted. A tier or licensing change can therefore take up
to 60 seconds to reach the access decision; record this in `KNOWN_LIMITATIONS.md` (D-75).

### 7.8 Entitlement overrides (REQ-ADM-005, 021, 022)

An unexpired override for a user and a game makes conditions 1 (subscription) and 2 (tier) pass
for that game. The licensing window, region and session limit still apply; a user with no plan
has a session limit of 1. Implement as one more private method in `EntitlementService` (E-3).

### 7.9 Administration and data endpoints (REQ-ADM-004, 017 to 019, 021 to 023)

| Endpoint | Access | Behaviour | Returns |
|---|---|---|---|
| `GET /api/v1/admin/accounts/{userId}/subscription` | ADMIN | Current subscription (or null), invoices, active sessions, overrides. Payment state is read-only. | 200 |
| `POST /api/v1/admin/accounts/{userId}/subscription/cancel` | ADMIN | Same rule as section 7.3 | 200; 409 |
| `POST /api/v1/admin/overrides` | ADMIN | Body `{"userId","gameId","reason","expiresAt"}`; reason 5 to 200 characters; `expiresAt` required and in the future | 201; 400 |
| `GET /api/v1/admin/overrides?userId=` | ADMIN | | 200 |
| `GET /api/v1/admin/audit` | ADMIN | Section 3.2 | 200 |
| `GET /api/v1/me/export` | token | 200 `{"subscriptions","invoices","sessions"}` |
| `DELETE /api/v1/internal/users/{userId}/data` | SERVICE | Deletes that user's play sessions and overrides. Keeps subscriptions, invoices and audit rows (REQ-DAT-015). 204. |

No endpoint changes a price, a payment outcome or a billing date (REQ-ADM-023). Add one test
that `PUT /api/v1/admin/accounts/1/subscription` is refused.

## 8. web-frontend

### 8.1 Sign-in state (rule E-8; REQ-SEC-006 without `Secure`)

- Two cookies, both HttpOnly, SameSite=Strict, Path=/: `gf_token` (Max-Age 840, one minute less
  than the token's life) and `gf_refresh` (Max-Age 7 days). No `Secure` flag (D-49 stands).
- One interceptor runs before every page: when `gf_token` is missing and `gf_refresh` is
  present, it calls `POST /api/v1/auth/refresh`, sets both cookies and continues the request
  with the new token. If the refresh fails, both cookies are cleared.
- A 401 from a service still clears both cookies and redirects to `/login?expired`.
- Logout calls `POST /api/v1/auth/logout`, then clears both cookies.
- All of this stays in `TokenCookie` and the interceptor.

### 8.2 Pages added or changed

| Page | Shows | Calls |
|---|---|---|
| Every page (signed in) | Navigation: profile name and avatar, Favorites, History, Account; "Admin" for an administrator. **Grace banner** on every authenticated page while the subscription is GRACE: "Your last payment failed. Your access ends on {date}." with an "Update payment" link (REQ-SUB-023). | Auth, Subscription |
| `GET /profiles`, `POST /profiles/{id}/select` | "Who's playing?" picker. Shown after login when the account has more than one profile, and whenever a page that needs a profile finds none selected. | Auth |
| `GET /account/profiles` and its POST forms | Create, rename, change avatar, delete (with a confirmation step naming what is deleted). Avatars are coloured circles with the profile's initial; no image files. | Auth |
| `GET /` (changed) | A favorite button on each card when a profile is selected. When nothing matches: the existing no-results state plus "Popular on GameFlix" (REQ-CAT-019). | Catalog |
| `GET /games/{id}` (changed) | Favorite button; "Moves to {plan} on {date}" when `upcomingTierChange` is set | Catalog, Subscription |
| `GET /favorites`, `GET /history` | The profile's lists; unavailable games are greyed with "No longer available" | Catalog |
| `GET /plans` (changed) | With a subscription: "Current plan" on the user's plan; "Upgrade" on higher plans (goes to a page showing the prorated amount with simulated Pay and Decline buttons); "Switch at renewal" on lower plans; a pending change with "Keep my current plan" | Subscription |
| `GET /account` (changed) | Sections: **Plan** (status, period end, Cancel with a confirmation step, pending change, simulated payment method switch labelled "Simulation only"); **Billing history** (invoices); **Sessions** (profile, device, started, last seen, End); **Security** (change password); **Privacy** (marketing consent switch, "Download my data", "Delete my account") | Auth, Subscription |
| `GET /account/payment` | "Update payment": simulated Pay and Decline for GRACE or PAST_DUE | Subscription |
| `POST /account/export` | Shows the one-time download link, its expiry date, and "This link works once." | Auth |
| `GET/POST /account/delete` | Password and username confirmation; then the recovery code, shown once, with "Save this code. It is the only way to restore your account within 14 days." | Auth |
| `GET/POST /account/recover` | Username and recovery code (linked from the login page) | Auth |
| `POST /play/{gameId}` (changed) | Sends a short device description built from the browser's User-Agent. The playing page includes the heartbeat script. | Subscription |
| `GET/POST /register` (changed) | An unchecked "Send me GameFlix news and offers" checkbox, separate from everything else | Auth |
| 429 page | Section 5 | none |

### 8.3 Administrator pages (REQ-ADM-001 to 023)

Shown only when `GET /api/users/me` says the role is ADMIN; every other user gets the 404 page.
The services enforce the role regardless.

| Page | Does |
|---|---|
| `/admin` | Links to the pages below |
| `/admin/games`, `/admin/games/new`, `/admin/games/{id}` | List every game with status; create; edit fields, licensing window, regions and genres; Publish, Archive, Delist; tier schedule (add a future entry, edit or remove one that has not started) |
| `/admin/accounts` | Search by username or email. Result page: account, region (change), lock state (unlock), profile count, subscription and payment state (read-only), invoices, active sessions, overrides; "Cancel subscription"; "Create override" (game, reason, expiry) |
| `/admin/audit` | The three services' audit logs, newest first, with a service filter |

### 8.4 Access rules for pages

Pages that need a profile (play, favorites, history) redirect to `/profiles` when
`selectedProfileId` is null. All forms keep relying on SameSite=Strict (D-49). Keep landmarks,
labels and field-level errors on every new page.

### 8.5 Heartbeat script

One file, `static/js/heartbeat.js`, under 40 lines and commented for a learner. Every 60
seconds it sends `POST /play/sessions/{id}/heartbeat` (a frontend route that forwards to
Subscription with the cookie's token). On 403 it shows the denial message and stops; on 409 it
shows "This session has ended." and stops; on a network error it tries again next time.

## 9. Engineering practices

### 9.1 API contract (REQ-MNT-004, 005)

- One OpenAPI 3.1 file per service: `docs/api/auth.openapi.json`, `catalog.openapi.json`,
  `subscription.openapi.json`, listing every path, method, access rule and response status.
- `ApiContractTest` in each service loads the file with Jackson and the controllers' mappings
  from Spring (a web-slice test, no database). It fails when a path and method is in the file
  but not in the code, or in the code but not in the file. It runs in `./mvnw verify`, so CI
  fails on drift. It does not compare request or response bodies (D-76).

### 9.2 Accessibility gate (REQ-USA-001, 007)

A separate CI job, `accessibility`: build the JARs, create `.env` with `scripts/make-env.sh`,
`docker compose up -d --wait`, then run the axe command-line scanner (pinned version) against
`/`, `/login`, `/register`, `/plans` and one game page, saving JSON. A small script fails the
job when any violation has impact `critical` or `serious`. Signed-in pages are not scanned
(D-77). Fix whatever it reports in the templates.

### 9.3 Performance check (REQ-PRF-001 to 006)

`tools/LoadCheck.java`: one plain Java file (no dependencies, run with `java LoadCheck.java`)
that drives 100 concurrent users for 30 seconds each against catalog search, the plans list,
the home page and play requests, then prints the 95th and 99th percentile times beside the SRS
thresholds. Run it against the Compose stack, save the output in `docs/evidence/`, and report
the numbers in `docs/PERFORMANCE.md`. It is reported, not enforced in CI.

### 9.4 CI

Keep the four-module matrix and every existing step. The auth job's MySQL container now gets
its tables from Flyway. Add the `accessibility` job. Pin new actions to full commit hashes.

## 10. Seed data and demo tools

- Seeds (only on empty tables): each seeded game gets one tier-schedule entry; one tier-3 game
  also gets a future entry dropping it to tier 2 in 10 days. (Since run 31, D-123, the data file
  schedules three tier changes: Hollow Crown of Vael and Cinder Crown to tier 2 in 10 days,
  Rustline to tier 1 in 5 days.)
- `.env.example` and `scripts/make-env.sh`: add every new variable with a comment. When `.env`
  already exists, append only the missing non-secret keys; never print the file.
- `scripts/flow-check.sh`: turn the phase 4 curl checks into a re-runnable script (R0), and add
  checks for each phase's features as they are built. It exits non-zero on any failure.
- `scripts/demo-time-travel.sh <username> <what>`: a demo aid that changes dates in this
  project's Compose MySQL only, so the lifecycle can be shown without waiting: `renew-due`
  (sets the user's `period_end` to one minute ago), `grace-over` (sets `grace_started_at` to 8
  days ago), `deletion-due` (sets `deletion_requested_at` to 15 days ago). Print what changed.
  State plainly in the script and the README that this is a demo tool, not a product feature.
- `scripts/demo-reset.sh` keeps working and also clears the new tables (it recreates the volume).

## 11. Phases and gates

Unattended, as in release 1 (D-66). Work each phase on a branch named `r2/phase-N`. When its
gate passes **and** every earlier test and `scripts/flow-check.sh` still pass, fast-forward
`main` to it and push. A phase that cannot pass after three different fixes is pushed as its
branch, left unmerged, and written up in `docs/STATUS.md`; continue with later phases that do
not depend on it, branching from `main`. **`main` must never hold a failing test.**

| Phase | Build | Depends on | Gate (checked with commands; evidence in `docs/evidence/r2-phase-N.txt`) |
|---|---|---|---|
| R0 Safety | Tag the current commit `v1.0-demo` and push the tag. Write `scripts/flow-check.sh`. Record the fallback in `STATUS.md`: `git checkout v1.0-demo` then `scripts/demo-reset.sh`. Apply section 15 to `CLAUDE.md`. Append section 14 to `DECISION_LOG.md`. | | 54 of 54 tests pass; flow check passes; the tag exists on GitHub |
| R1 Foundations | Section 3: Flyway, correlation id, audit log, key ids, `CurrentUser.profileId`, service token, job switch | R0 | A new volume starts from migrations alone; the existing volume starts (baseline); a token's header shows `kid`; a token signed with a previous key is accepted and one with an unknown `kid` is 401 |
| R2 Account security | Sections 4.2, 4.3, 4.5, 5, 8.1 | R1 | Ten wrong passwords lock the account and the right password is then refused; refresh rotates; a reused refresh token kills its family; a password change forces a new login; the fourth registration from one address is 429 |
| R3 Profiles | Section 4.4 and the profile pages | R2 | Sixth profile is 409; last profile cannot be deleted; a token after `select` carries `profileId` and keeps it through a refresh |
| R4 Catalog | Section 6.1 to 6.5 and their pages | R3 | A scheduled tier entry changes `tierRank` in access-rules once its time passes; "embr" finds "Ember Wastes Run" and a title-prefix match ranks above a typo match; favorites and history survive a restart; deleting a profile empties its library |
| R5 Subscription lifecycle | Sections 7.1 to 7.5 and their pages | R1 | With `demo-time-travel.sh`: a renewal with an OK method extends the period; a FAILING one enters GRACE with access kept and the banner shown; after 7 days it is PAST_DUE with access denied; recovery returns it to ACTIVE; cancel keeps access until the period ends, then EXPIRED; an upgrade charges the prorated amount; a downgrade applies at renewal |
| R6 Sessions and entitlement | Sections 7.6 to 7.8, 8.5 | R3, R4, R5 | A heartbeat keeps a session past 180 seconds; a session with no heartbeat is closed as STALE; a heartbeat after the subscription expires ends the session with NO_SUBSCRIPTION; with Catalog stopped, a cached game still plays and an uncached one is 503; an override lets a user with no plan play |
| R7 Administration | Sections 4.7, 6.6, 7.9, 8.3 | R4, R5, R6 | A USER token gets 403 on every admin endpoint; create, publish, delist and archive change what the public catalog shows; a past tier entry cannot be edited; every action appears in the audit log with before and after values |
| R8 Account data | Sections 4.6 and its pages | R2, R4, R5 | The export holds data from all three services and its link works exactly once; deletion is refused with an ACTIVE subscription; after deletion, login is refused and the recovery code restores it; with `deletion-due`, the job anonymizes the account and the other services' data is gone while invoices remain |
| R9 Engineering | Section 9 | R7, R8 | Removing one path from an OpenAPI file makes `./mvnw verify` fail (then restore it); the axe scan reports no critical or serious violation locally, if Node is available; `LoadCheck` output saved; Trivy still finds no CRITICAL in any image |
| R10 Documents | Section 12 | all | A fresh clone reaches a running stack by the README alone; `flow-check.sh` passes on it |

## 12. Tests and records

**Tests.** Every rule in this file gets a Mockito unit test in the service that owns it, with a
fixed `Clock` and mocked repositories and clients; one test per branch of each table above
(each lifecycle transition, each heartbeat case, each search score, lockout at 9 and at 10
failures, refresh reuse, the proration arithmetic with one worked example, the cache fresh and
expired, the override). Unit tests still need no MySQL. Add integration tests to
`AuthApiTests` for lockout, refresh and profiles. Each test keeps its three-line comment.

**Records** (CLAUDE.md "Records" still applies in full):

- `docs/KNOWN_LIMITATIONS.md`: remove what is now built; keep the four rows of section 1 and
  add the limits this file names.
- `docs/TECH_DEBT.md`: close TD-01; update TD-05 and TD-08; add the new shortcuts (in-memory
  rate limiter and cache, code-level append-only audit, contract test depth, unscanned
  signed-in pages, no CSRF tokens on administrator forms).
- ADRs: ADR-004 becomes "Superseded by ADR-005". New: ADR-005 Flyway migrations; ADR-006
  refresh tokens with rotation; ADR-007 scheduled lifecycle jobs and simulated renewals;
  ADR-008 service tokens for calls with no user.
- One walkthrough per new feature in `docs/walkthroughs/`, in the existing format.
- `docs/VERIFICATION.md`, `docs/TEST_REPORT.md`, `docs/AI_DISCLOSURE.md`, each module's README,
  the root README (new variables, new scripts, administrator sign-in, the demo tools) and
  `docs/RUNBOOK.md` (start, stop, roll back to a tag, rotate the signing key).
- `CHANGELOG.md`: a `2.0.0` section, one line per user-visible change.
- `docs/SPEC.md`: do not rewrite it. Add one line at the top pointing to this file.
- `docs/STATUS.md`: rewritten at the end, in the same shape as today.

## 13. Traceability

| Feature | Section | SRS | Phase |
|---|---|---|---|
| Flyway migrations | 3.1 | REQ-MNT-002, 003 | R1 |
| Audit log | 3.2 | REQ-ADM-024; REQ-CMP-009, 010 | R1 |
| Signing-key rotation | 3.3 | JWT memo, recommendation 3 | R1 |
| Account lockout | 4.2 | REQ-ACC-023, 025 | R2 |
| Refresh tokens | 4.3, 8.1 | REQ-SEC-003 to 006 (no `Secure`) | R2 |
| Password change | 4.3 | REQ-ACC-029, 031 | R2 |
| Marketing consent | 4.5 | REQ-DAT-016 to 019; REQ-CMP-004 to 006 | R2 |
| Rate limiting | 5 | REQ-SEC-007 to 009 | R2 |
| Profiles | 4.4 | REQ-ACC-032 to 037, 039, 040 | R3 |
| Tier schedules | 6.1, 6.6 | REQ-CAT-003, 022; REQ-ADM-013 to 016 | R4, R7 |
| Favorites | 6.2 | REQ-CAT-012, 013 | R4 |
| Play history | 6.3 | REQ-CAT-007, 008 | R4 |
| Search | 6.4 | REQ-CAT-015 to 017, 019 | R4 |
| Cancellation | 7.3 | REQ-SUB-009, 029 to 032 | R5 |
| Renewal and grace | 7.4 | REQ-SUB-020 to 023, 026 to 028 | R5 |
| Plan changes | 7.5 | REQ-SUB-034 to 039 | R5 |
| Heartbeat and stale sessions | 7.6 | REQ-ENT-015 to 023 | R6 |
| Access-rules cache | 7.7 | REQ-ENT-025 to 027 | R6 |
| Entitlement overrides | 7.8 | REQ-ADM-005, 021, 022 | R6, R7 |
| Administrator screens | 4.7, 6.6, 7.9, 8.3 | REQ-ADM-001 to 004, 006 to 012, 017 to 020, 023 | R7 |
| Data export | 4.6 | REQ-DAT-001 to 003, 005 to 007; REQ-CMP-001 | R8 |
| Account deletion | 4.6 | REQ-DAT-008 to 010, 012 to 015; REQ-CMP-002, 003, 008 | R8 |
| API contract tests | 9.1 | REQ-MNT-004, 005 | R9 |
| Accessibility gate | 9.2 | REQ-USA-001, 007 | R9 |
| Performance check | 9.3 | REQ-PRF-001 to 006 (reported) | R9 |

## 14. Decision log entries to append (copy these rows as written)

These rows are already in `DECISION_LOG.md`. Your own choices continue from D-80, "Proposed by
Claude Code, Pending review", as `docs/conventions.md` says.

| # | Date | Decision | Why | Alternatives considered | Proposed by | Status |
|---|------|----------|-----|-------------------------|-------------|--------|
| D-65 | 2026-12-03 | Build every feature deferred in `KNOWN_LIMITATIONS.md` except those needing a system outside the application: all email (including verification and password reset), Stripe, and HTTPS. Specified in `docs/SPEC-R2.md`. Replaces the cuts in D-01 and D-20 and the "do not build" half of D-24, and reverses D-05 (Flyway), D-06 (refresh tokens), D-07 (search), D-08 and D-45 (scheduled jobs, EXPIRED), D-21 (heartbeat) and D-39 (`CurrentUser` in Catalog). | Debra: the release 1 build took Claude Code about an hour, and five days remain before the video. | Add only the heartbeat and play history (Claude's suggestion); leave the build frozen. | Debra | Accepted. Trade-off recorded: far more code for Debra to be able to explain by Dec 8 (A-14); she plans UX work and explanatory documents after the build. Claude's Nov 30 estimate of 2 to 3 weeks (D-24) assumed a gated, reviewed pace. |
| D-66 | 2026-12-03 | Claude Code runs phases R0 to R10 unattended, as in D-25, each phase on its own branch and merged to `main` only when its gate and all earlier checks pass. The working release 1 state is tagged `v1.0-demo` first. | Debra asked for an unattended run; the graded demo must not be put at risk. | Build straight on `main` as in release 1; gate each phase on Debra's review. | Debra (unattended run); Claude (tag and branches) | Accepted |
| D-67 | 2026-12-03 | Where an SRS requirement relies on email, keep the requirement and replace only the email step: the export link is shown on the account page; deletion is confirmed by password and typed username; a recovery code is shown once in place of an emailed recovery link; no notification emails. | Email is excluded by D-65. | Leave export and deletion out entirely. | Claude (chat) | Pending review |
| D-68 | 2026-12-03 | Renewals, upgrades and payment recovery use the simulated payment of D-02: each subscription has a simulated payment method (OK or FAILING) and Pay or Decline buttons. `scripts/demo-time-travel.sh` moves dates in the local database so the lifecycle can be demonstrated. | Stripe is excluded by D-65; a month cannot be waited out in a demo. | A hidden "advance the clock" endpoint in the service (a product-side backdoor). | Claude (chat) | Pending review |
| D-69 | 2026-12-03 | A locked account gets the same generic 401 as any failed login. An administrator can unlock it. | A-07 requires a generic login failure, and with no email there is no private channel to tell the owner. | 423 Locked with a message (tells an attacker the account exists). | Claude (chat) | Pending review |
| D-70 | 2026-12-03 | Typo-tolerant and prefix search is done in Java with a four-level score and edit distance, inside `GameService`. D-36 stands. | No search engine may be added (D-65), and MySQL full-text search has no typo tolerance. Java rules stay unit-testable. | MySQL full-text search (prefix only); a fuzzy-matching library. | Claude (chat) | Pending review. TD-05 remains. |
| D-71 | 2026-12-03 | Auth may call Catalog and Subscription (profile deletion, export, deletion). For work with no signed-in user it signs a 60-second token with role SERVICE, accepted only on `/api/v1/internal/**`. | Deleting and exporting data spans services; the job that anonymizes accounts has no user token. | The frontend coordinates the calls; a separate service credential. | Claude (chat) | Pending review |
| D-72 | 2026-12-03 | Rate limits are enforced in the web frontend, in memory. | The SRS assigns them to the web application; only the frontend sees the browser's address. | A limiter in Auth; a gateway. | Claude (chat) | Pending review. Technical debt. |
| D-73 | 2026-12-03 | The audit log is append-only by code (no update or delete in the repository), not by database permissions. | Each service's MySQL user owns its schema, so it cannot be denied UPDATE on one table without changing the init script and losing Flyway's rights. | Database triggers that reject UPDATE and DELETE; a separate audit database user. | Claude (chat) | Pending review. Technical debt against REQ-CMP-010. |
| D-74 | 2026-12-03 | An entitlement override only grants: it lets one user play one game without the subscription and tier conditions until it expires. There is no blocking override. | REQ-ADM-021 asks for an expiry and a reason and says nothing of blocking. | Grant and block overrides, with a sixth reason code. | Claude (chat) | Pending review |
| D-75 | 2026-12-03 | The entitlement cache holds a game's access rules in the Subscription Service for up to 60 seconds. | Our play request asks Catalog for rules (TD-08); caching that call is the nearest fit to REQ-ENT-025 to 027. | Cache the whole decision per user and game. | Claude (chat) | Pending review. Tier and licensing changes can lag by 60 seconds. |
| D-76 | 2026-12-03 | Each service keeps a hand-maintained OpenAPI 3.1 file, and a test fails the build when its paths and methods drift from the controllers. Bodies are not compared. | Needs no generator and no running database. | Generate the file from the code with a library; full contract testing. | Claude (chat) | Pending review. Technical debt. |
| D-77 | 2026-12-03 | The accessibility gate scans the public pages only. | The command-line scanner cannot sign in. | A scripted browser that signs in first. | Claude (chat) | Pending review. Technical debt. |
| D-78 | 2026-12-03 | Not part of release 2: the `company` table, hero image, age ratings, trailer URL, Gitleaks, a coverage gate and RabbitMQ. | None was on the deferred list that D-65 covers. | Include them. | Claude (chat) | Pending review |
| D-79 | 2026-12-07 | Release 2 is built as 28 one-pass runs under `work/`, each with its own `idea.md`, acceptance tests written first, an independent review and one definition of done, `scripts/verify.sh`. Replaces the ten phases of D-66 and SPEC-R2 section 11; the unattended run, the `v1.0-demo` tag and "merge to `main` only when everything passes" stay. `CLAUDE.md` becomes a short router and its rules move unchanged to `docs/conventions.md`. | Debra asked for the plan to be set up for a one-pass build. No release 2 code existed yet (last commit Dec 3). Small runs can be verified and thrown away one at a time. | Run the ten large phases as written on Dec 3. | Debra (one-pass build); Claude (chat) (the split into 28 runs) | Accepted. The split, the order and each run's "Done when" list are Claude's and pending Debra's review. |

## 15. Changes to CLAUDE.md (apply in phase R0)

1. Top: "What to build is in `docs/SPEC.md` **and `docs/SPEC-R2.md`. Where they disagree,
   SPEC-R2.md wins.**"
2. "Unattended run": replace "SPEC.md section 10, phases 0 to 6" with "SPEC-R2.md section 11,
   phases R0 to R10 (D-66)", and add the branch-per-phase rule from that section.
3. "When to stop": replace the last bullet with "A step would need email, Stripe, HTTPS or any
   other system outside this folder's Compose stack."
4. Stack rules: delete "no Flyway" from the list of things not to use. Add: "Schema changes are
   Flyway migrations; never edit a committed migration."
5. Code style: replace the bullet about deferred features with "Build what SPEC-R2.md asks for
   and nothing more. Use the E-1 to E-8 extension points in SPEC.md section 11 where they
   apply." Add: "JavaScript only where SPEC-R2.md names it."
6. Everything else stays, including the comment rules: Debra must be able to explain every
   line, and this release makes that harder, so the Javadoc, step comments and walkthroughs
   matter more, not less.
