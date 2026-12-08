# Plan: 35-game-page

1. Acceptance tests (subagent). Commit.
2. Catalog `GameDetailResponse.leavingOn`; web `GameDetail.leavingOn`, `AccessCheck`,
   `AccessCheckCondition`, `AccessRow`; `SubscriptionClient.accessCheck`.
3. `CatalogPageController.addGamePageExtras` (checklist, sessions line, leaving texts, breadcrumb,
   release date, plan names, More like this); `planNamesFrom` shared with the catalog page.
4. New `game.html`; CSS sections "Game page" and "Access checklist"; flow checks.
5. Quick verify, commit, full verify, screenshots and axe, review, records, merge.
