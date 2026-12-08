# Backlog: GameFlix release 2

Runs in order. Each run is specified in `work/active/<slug>/idea.md` (moved to `work/done/`
when finished). Status is one of queued, active, done, blocked. A run may start only when
every run it depends on is done. The full specification is `docs/SPEC-R2.md`; the section
numbers below point into it.

| # | Slug | Goal | SPEC-R2 | Depends on | Status |
|---|---|---|---|---|---|
| 01 | 01-safety-net | Tag the release 1 demo, add the re-runnable flow check, record the decisions | 10, 14 | | done |
| 02 | 02-flyway | Flyway migrations in all three services; Hibernate only validates | 3.1 | 01 | done |
| 03 | 03-audit-and-correlation | Correlation id, source address and an append-only audit log per service | 3.2 | 02 | done |
| 04 | 04-key-ids-and-service-token | Signing-key ids, `profileId` in `CurrentUser`, the SERVICE role, the jobs switch | 3.3 to 3.6 | 01 | done |
| 05 | 05-lockout | Lock an account after ten failed logins | 4.2 | 02, 03 | done |
| 06 | 06-refresh-tokens | Rotating refresh tokens and the two sign-in cookies | 4.3, 8.1 | 02 | done |
| 07 | 07-password-and-consent | Change password; marketing consent | 4.3, 4.5 | 03, 06 | done |
| 08 | 08-rate-limiting | Login and registration limits in the frontend | 5 | 01 | done |
| 09 | 09-profiles-api | Up to five profiles per account; `profileId` in the token | 4.4 | 03, 04, 06 | done |
| 10 | 10-profiles-pages | "Who's playing?" picker and profile management pages | 8.2 | 09 | done |
| 11 | 11-tier-schedule | A game's tier comes from a schedule | 6.1 | 02 | done |
| 12 | 12-search | Typo-tolerant, prefix search ordered by relevance | 6.4 | 01 | done |
| 13 | 13-favorites | Favorites per profile | 6.2 | 04, 10 | done |
| 14 | 14-play-history | Play history, popular titles, deleting a profile's library | 6.3, 6.5 | 13 | done |
| 15 | 15-subscription-states | New statuses, invoices, the current-subscription shape, cancellation | 7.1 to 7.3 | 02 | done |
| 16 | 16-renewal-and-grace | Renewal job, grace period, past due, recovery, the grace banner | 7.4, 10 | 04, 15 | done |
| 17 | 17-plan-changes | Prorated upgrades and scheduled downgrades | 7.5 | 16 | done |
| 18 | 18-sessions-and-heartbeat | Profile on sessions, heartbeat, stale-session job | 7.6, 8.5 | 10, 14, 16 | done |
| 19 | 19-cache-and-overrides | Access-rules cache; entitlement overrides in the decision | 7.7, 7.8 | 18 | done |
| 20 | 20-admin-catalog | Administrator game and tier-schedule management | 6.6, 8.3 | 03, 11 | done |
| 21 | 21-admin-accounts | Administrator account lookup, region, unlock, cancel, overrides | 4.7, 7.9, 8.3 | 05, 09, 15, 19 | done |
| 22 | 22-audit-viewer | Administrator page showing the three audit logs | 8.3 | 20, 21 | done |
| 23 | 23-data-export | One-time download of an account's data from all three services | 4.6 | 03, 09, 14, 15 | done |
| 24 | 24-account-deletion | Deletion with a recovery code, then anonymization after 14 days | 4.6 | 04, 18, 23 | done |
| 25 | 25-api-contract | OpenAPI files and a test that fails on drift | 9.1 | 22, 24 | done |
| 26 | 26-accessibility-gate | axe scan of the public pages as a CI job | 9.2 | 22, 24 | done |
| 27 | 27-performance-check | A load check reported against the SRS thresholds | 9.3 | 19 | done |
| 28 | 28-release-documents | README, ADRs, limitations, runbook, changelog 2.0.0, status | 12 | all earlier runs that are done | done |
| 29 | 29-follow-ups | Debra's follow-ups: `user_id` indexes and a new load check, the jobs switch in Compose, per-word search matching | 6.4, 9.3, 3.6 | 28 | done |
| 30 | 30-design-foundation | Self-hosted Bootstrap and fonts, the dark GameFlix theme, new top bar and footer, screenshots script | DESIGN.md | all of 01 to 29 that are done | queued |
| 31 | 31-catalog-data | 100 games and 11 genres seeded from a data file; home-page rows endpoint | DESIGN.md | 30 | queued |
| 32 | 32-cover-art | Cover import script, covers served from the app, generated fallback covers | DESIGN.md | 31 | queued |
| 33 | 33-catalog-page | The catalog page: hero, chips, rows, cover cards, paged grid | DESIGN.md | 32 | queued |
| 34 | 34-access-explain | An endpoint that explains the access decision without starting a session | DESIGN.md | 30 | queued |
| 35 | 35-game-page | The game page with the action panel and "Your access" checklist | DESIGN.md | 33, 34 | queued |
| 36 | 36-account-and-plans | Plans, checkout, account, profiles, favorites, history and play pages | DESIGN.md | 33 | queued |
| 37 | 37-admin-and-polish | Administrator pages, remaining forms and error pages, consistency pass, documents | DESIGN.md | 35, 36 | queued |

Run 28 starts when every other run is done or blocked, and documents what was actually built.
