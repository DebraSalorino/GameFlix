# Walkthroughs

Each file traces one request end to end: file, method, what happens, which spec item. Read them
beside the code (the run's `work/done/<slug>/` folder has its spec, review and result).

## Release 1 (docs/SPEC.md, modules M-01 to M-08)

| Feature | File |
|---|---|
| Register with a region, sign in, read the account (M-01) | `register-and-sign-in.md` |
| Legacy `POST /register` and `POST /login` (M-02) | `legacy-endpoints.md` |
| Browse, search and view a game (M-03) | `browse-catalog.md` |
| The catalog pages (M-03, frontend) | `catalog-pages.md` |
| Plans, checkout and the simulated payment (M-04) | `subscribe-and-checkout.md` |
| Play: the access decision and sessions (M-05, M-06) | `play-access-decision.md` |
| Sign-in pages, the cookie and the 401 redirect (M-01, E-8) | `sign-in-pages.md` |
| Plans, checkout, payment and play in the browser | `subscribe-and-play-pages.md` |
| From `docker compose up` to a green pipeline (M-08) | `stack-and-pipeline.md` |

## Release 2 (docs/SPEC-R2.md, one row per backlog run)

| Run | File |
|---|---|
| 01-safety-net | none: its record is `scripts/flow-check.sh` and the Fallback section of `docs/STATUS.md` |
| 02-flyway | `flyway-startup.md` |
| 03-audit-and-correlation | `audit-log-and-correlation.md` |
| 04-key-ids-and-service-token | `key-ids-and-service-token.md` |
| 05-lockout | `account-lockout.md` |
| 06-refresh-tokens | `refresh-tokens.md` |
| 07-password-and-consent | `password-and-consent.md` |
| 08-rate-limiting | `rate-limiting.md` |
| 09-profiles-api | `profiles-api.md` |
| 10-profiles-pages | `profiles-pages.md` |
| 11-tier-schedule | `tier-schedule.md` |
| 12-search | `search.md` |
| 13-favorites | `favorites.md` |
| 14-play-history | `play-history.md` |
| 15-subscription-states | `subscription-states.md` |
| 16-renewal-and-grace | `renewal-and-grace.md` |
| 17-plan-changes | `plan-changes.md` |
| 18-sessions-and-heartbeat | `sessions-and-heartbeat.md` |
| 19-cache-and-overrides | `cache-and-overrides.md` |
| 20-admin-catalog | `admin-catalog.md` |
| 21-admin-accounts | `admin-accounts.md` |
| 22-audit-viewer | `audit-viewer.md` |
| 23-data-export | `data-export.md` |
| 24-account-deletion | `account-deletion.md` |
| 25-api-contract | `api-contract.md` |
| 26-accessibility-gate | `accessibility-gate.md` |
| 27-performance-check | `load-check.md` |
| 28-release-documents | none: documents only |

## UX backlog (docs/design/DESIGN.md, runs 30 to 37)

| Run | File |
|---|---|
| 30-design-foundation | `design-foundation.md` |
| 31-catalog-data | `browse-catalog.md` (seed data, home page rows) |
| 32-cover-art | `cover-art.md` |
| 33-catalog-page | `catalog-page.md` |
| 34-access-explain | `access-check.md` |
| 35-game-page | `game-page.md` |
| 36-account-and-plans | `account-and-plans.md` |
| 37-admin-and-polish | `admin-and-polish.md` |
