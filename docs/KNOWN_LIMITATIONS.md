# Known limitations

Every feature that is still **not built** (docs/SPEC.md section 2 and docs/SPEC-R2.md section 1;
decisions D-01, D-20, D-24, D-65), and every limit of what was built. Release 2 is complete: all
28 backlog runs are done and none is blocked (`work/backlog.md`), so profiles, tier schedules, the
subscription lifecycle, administration, export and deletion are built and appear below only as
limits. This is the roadmap for
the final video's "future ideas" and for the maintenance plan.

**About the SRS column:** the SRS numbers were supplied by Claude (in the claude.ai chat) from
Debra's SRS on 2026-12-02 (prompt P-02); the numbers that were already here came from
`docs/SPEC.md` and `DECISION_LOG.md`. Signing-key rotation has no SRS requirement; it comes from
the JWT security memo, recommendation 3.

"E-n" refers to the "Built to extend" rules in docs/SPEC.md section 11, which this build follows
so the addition does not force a rewrite.

## Deferred features

| Feature | SRS numbers | Why deferred | How it would be added |
|---|---|---|---|
| Email verification and all email | REQ-ACC-017 to 020, 024, 030; REQ-AVL-003, 004 (user story AC-1.1 is met without verification) | Needs a mail service and a verification flow; 8 days to the deadline (D-20). | Add `users.email_verified_at`, a token table and an email sender; refuse login until verified. |
| Password reset (forgotten password) | REQ-ACC-026 to 028 | Needs email to prove who is asking (D-65). Password **change** is built (run 07, REQ-ACC-029, 031). | A reset link by email once a mail service exists. |
| Stripe payments | REQ-SUB-017 to 019 (REQ-SUB-001 to 016 are met with the simulated checkout) | Needs keys, a public webhook URL and signature checks (D-02, ADR-002). | A webhook controller that verifies Stripe's signature and calls `SubscriptionService.confirmPayment` (**E-5**). |
| HTTPS | REQ-SEC-010 | Local demo only (D-49). | TLS at a reverse proxy; then add `Secure` to the `gf_token` and `gf_refresh` cookies. |

## Limits of what was built

| Limit | Where | Note |
|---|---|---|
| Only 10 of the 100 games have cover art; the other 90 show a generated cover (drawn by `CoverController`, no AI). | Web (runs 32, 37) | D-116, D-118 |
| An unknown address shows the error page's general sentence ("Something went wrong. Please try again.") when no message is passed; the wording rule of runs 30 to 37 kept it. | Web (run 37) | |
| The API contract files are checked for paths and methods only; bodies, statuses and access rules are written by hand (REQ-MNT-004, 005). | Auth, Catalog, Subscription (run 25, D-76, TD-26) | |
| The accessibility gate (axe) scans five public pages only; signed-in and administrator pages are not scanned (after the redesign of runs 30 to 37 they are checked by tests and by Debra's browser check in `docs/STATUS.md`), and the CI job has not been seen running by Claude Code (REQ-USA-001, 007). | CI (run 26, D-77, TD-27) | Debra checks the job on GitHub Actions. |
| Performance (REQ-PRF-001 to 006) is reported, not enforced: after run 29's `user_id` indexes, search, API, page and the entitlement p99 thresholds pass; starting a session still misses p95 < 100 ms (116 ms, then 109 ms on a second run). | Subscription (runs 27 and 29, `docs/PERFORMANCE.md`, TD-28) | Synchronous play history and the default pool remain. |
| No CSRF tokens on any form, administrator forms included; the sign-in cookies are `SameSite=Strict`, which stops other sites from sending them. | Web frontend (TD-29) | |
| An access token cannot be revoked: after logout or a refresh-token family revocation it still works for up to 15 minutes. Two browser tabs refreshing at the same instant can look like token reuse and sign the user out. | All (ADR-006) | Refresh tokens (7 days) keep users signed in between. |
| One running subscription per user (checkout is refused while one is active). | Subscription | Plan changes (run 17) and expiry (run 16) are built. |
| Prices are the same numbers in every currency (no conversion). | Subscription | SPEC section 7. |
| Catalog search loads every game, then filters and scores it in Java (typo tolerance by edit distance, run 12). | Catalog (TD-05) | Fine for 100 games (run 31; `docs/PERFORMANCE.md`). |
| A whole-word match ("run" in "Ember Wastes Run") ranks below the start of a longer word ("Rune Ledger Tactics"), following the score levels of SPEC-R2 6.4. (Since run 29, D-113, a query mixing a typo and a word start, such as "embr was", finds the game.) | Catalog (runs 12, 29) | |
| Public catalog and plan endpoints answer 401 if an **invalid** token is sent. | Catalog, Subscription (D-40) | The frontend then asks the user to sign in again. |
| HIGH-severity findings remain in the images; only CRITICAL fails the build. | All images (TD-09) | |
| Renewal, grace and expiry happen on the lifecycle job's next run (every 60 seconds by default), not at the exact second; payment is simulated (no Stripe, no payment-failure email). After the job has been down for several periods it catches up one interval (and one invoice) per run, and the paying user has no access until it has. The grace banner's date is in UTC. | Subscription, web (run 16) | D-65, D-68 |
| Access rules are cached for 60 seconds, so a tier or licensing change, and also a game being unpublished (DRAFT, ARCHIVED, or no tier in effect), can take up to 60 seconds to reach the access decision and the heartbeat's "left the catalog" rule (D-63, D-98); an outage longer than that stops new plays (503). Blocking overrides are not built (D-74). | Subscription (run 19) | D-74, D-75, D-99 |
| Right after catalog-service is restarted, Auth could fail to reach it for a short while (a profile delete answered 503 once in testing); the cause was not pinned down. The flow check therefore pauses Catalog instead of restarting it. | Auth, Catalog (run 20) | Retry the delete; restarting the whole stack clears it. |
| `POST /api/v1/admin/overrides` does not check that the user or the game exists: Subscription does not call Auth or Catalog for this (rule E-1). The administrator page checks the account first; an API caller with an ADMIN token could still grant an override to an id that does not exist yet. | Subscription (run 21) | Use the administrator page; overrides expire. |
| The audit page's "all services" view builds page N from pages 0 to N of each service (stopping at a service's first empty page), so old pages cost more calls; the pages are separate requests, so a row written meanwhile can appear twice or be skipped on that view. | Web (run 22) | Filter by one service; reload the page (D-103). |
| The data export link is shown on screen only (no email, D-65/D-67): a user who closes the page before downloading must request a new export. | Auth, Web (run 23) | Request another export; old links expire after 7 days. |
| A data export stays in `data_export` after it is downloaded or expires (nothing purges it yet; run 24's anonymization removes an account's exports). The link counts as used once Auth hands the file over, so a download broken off in transfer spends it. Collecting can take longer than the web's 5-second read limit when a service is slow: the user then sees an error although the export was stored. There is no limit on how many exports a user requests. | Auth, Web (run 23) | Request another export. |
| After deleting the account, an access token already issued keeps working until it expires (at most 15 minutes), because each service checks tokens itself (ADR-001); refresh tokens are revoked at once. | Auth (run 24) | Wait 15 minutes; the web app clears its cookies at once. |
| For up to 15 minutes after a deletion request, the old access token can still buy a plan. Such an account is not anonymized while the plan renews: it stays PENDING_DELETION (shown on the administrator's account page) until an administrator cancels the plan (D-107). Wrong passwords on the deletion form are not counted toward the lockout (as for a password change). The recovery form has no rate limit (a 20-character code). | Auth, Subscription (run 24) | Administrator: cancel the plan on `/admin/accounts`; the next job run anonymizes the account. |
| The playing page must stay open for its heartbeat; a closed tab stops counting after 180 seconds and is closed as STALE by the next job run. Sessions from before run 18 have no profile or device. `play_session` has no version column: pressing "End" while a heartbeat waits for Catalog can be overwritten, and the session then goes STALE within 180 seconds. | Subscription, web (run 18) | |
| Subscriptions paid before run 15 have no INITIAL invoice, so their billing history is empty (`scripts/demo-reset.sh` gives fresh data). Two cancel requests at the same instant both succeed, the later `canceled_at` winning. The History page formats dates in the browser's language. | Subscription, web (run 15) | |
| Plan changes keep the billing interval (monthly or annual cannot be switched) and give no refunds or credits for a downgrade. The charge is computed again at the moment of paying, so it can differ by a cent from the quote shown; a double-click on Decline writes two FAILED invoices (also for payment recovery); a double-click on Pay shows the error notice after the first click succeeded; the month-end clamp (a period ending Feb 28 counts from Jan 28) can undercharge slightly. | Subscription, web (run 17) | Out of scope in the run's idea |
| A demo volume seeded before run 11 keeps every tier but has no scheduled tier change; run `scripts/demo-reset.sh` once to get Hollow Crown of Vael's "Moves to Premium". | Catalog (run 11) | |
| After a profile is deleted, access tokens that carry it keep working (and `/api/users/me` shows its id) for up to 15 minutes; the next refresh drops it. If the profile insert at registration failed on its own, the account would have no profile. | Auth (run 09) | Registration is not one transaction (SPEC.md 3). |
| A profile deleted on another device still counts as selected on this one (`ProfileCheck.hasSelectedProfile` is true) until its access token is refreshed, up to 15 minutes. | Web frontend (run 10) | Deleting it on this device sends the user to `/profiles`. |
| Rate limits live only in the web frontend's memory: counts are lost on restart, are per container, and the services' own APIs (for example `POST /api/auth/login` on port 8080) are not limited. All browsers behind one address share the per-address limit. | Web frontend (run 08, D-72) | Local `.env` raises the limits (D-87). |
| GameFlix records marketing consent but never sends marketing (no email system, D-65), so REQ-DAT-019 holds by construction. No password-change notice is sent. | Auth (run 07) | REQ-ACC-030 (notice email) not built. |
| After a password change, access tokens already issued to other devices keep working for up to 15 minutes; a refresh that was already in progress at that very moment can still hand out one new refresh token. | Auth (run 07) | Every refresh token is revoked in one statement. |
| A locked account is told nothing (generic 401, D-69) and no lock-notice email is sent (email is excluded, D-65); an administrator can unlock it at once (run 21); otherwise it unlocks after 30 minutes. | Auth (run 05) | REQ-ACC-024 (email) not built. |
| Ten wrong passwords lock any known account, so anyone who knows an email can lock its owner out for 30 minutes (the price of REQ-ACC-023). | Auth (run 05) | Rate limits (run 08) slow this down. |
| A wrong password for a known, unlocked account also writes its failure count, so it takes slightly longer than a refusal for an unknown or locked account; a careful attacker could tell these apart by timing. The bcrypt step itself costs the same on every path. | Auth (run 05 review) | Accepted: SPEC-R2 4.2 requires counting only real accounts. |
| During a signing-key rotation the Auth Service checks its own `/api/users/me` with the new key only; a user whose token was signed with the old key is asked to sign in again once. | Auth (D-82, docs/RUNBOOK.md) | Catalog and Subscription accept the previous key. |
| The SERVICE role (calls with no user) is trusted on `/api/v1/internal/**` because it is signed with the shared secret; anyone holding the secret could mint one. | Catalog, Subscription (D-71, ADR-001) | Same trust model as user tokens. |
| A service can only start on an empty schema or one created by GameFlix release 1 (or migrated by Flyway). Any other existing schema without Flyway history stops startup. | Auth, Catalog, Subscription (ADR-005, TD-03) | Use the Compose volume, or an empty schema. |
| `scripts/import-covers.sh` needs macOS (`sips`) and `jq`; on another system it stops with a message. | Scripts (run 32) | D-118 |
| The game, favorites and history pages find a game's cover from its stored address (`/covers/<slug>.jpg`), not its slug; a cover an administrator sets to any other local address shows a generic drawn cover on those pages. | Web (run 32) | D-118 |
