# Plan: 36-account-and-plans

1. Acceptance tests (subagent). Commit.
2. Templates: plans (three panels, "Current plan", includes line), account (notices, five panels),
   checkout, upgrade, pay, payment, cancel-confirm (narrow panel, order summary), profiles picker,
   manage profiles (panels), favorites and history (cover cards, `cover-card-gone`), play (cover,
   start time; heartbeat ids kept). No `style=`.
3. `SubscriptionPageController`: `includesLines`, `playCover` (CatalogClient, last argument);
   `PlayedGame.genres/leavingSoon/tierRequired`.
4. CSS sections: Narrow pages, Order summary, Plans, Account, Profiles picker, Favorites and
   history, Play page.
5. Verify, screenshots, axe on /plans and /login, review, records (STATUS browser checklist).
