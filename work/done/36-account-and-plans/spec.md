# Spec: 36-account-and-plans

Traces to `idea.md` (Behavior; Done when 1 to 6), DESIGN.md "Panel", "Page layouts: Plans,
Account, Profiles picker, Sign in, register and other forms", "Cover card".

## Contract
| Part | Shape |
|---|---|
| Rule | Looks only: every form field name, action URL, parameter and message text stays (flow checks and tests read them). No `style=` attribute remains in the templates this run touches. |
| CSS | New sections in `gameflix.css`: "Narrow pages" (`.gf-narrow`: centred, max-width 640px; `.gf-narrow-wide`: 768px), "Plans" (`.gf-plans` grid of three `.gf-plan` panels, one column under 768px; `.gf-plan-current` marked with a 2px accent border and a "Current plan" badge), "Account" (`.gf-account` two-column grid of `.gf-panel` sections, one column under 900px), "Profiles picker" (`.gf-picker` centred; `.gf-picker-tile` 96px avatar and name, at least 44px target), "Order summary" (`.gf-summary` details list). |
| Plans `/plans` | A `div.gf-plans` with one `section.gf-panel.gf-plan` per plan (aria-labelledby its `h2` name): monthly and annual price lines (existing text "14.99 EUR per month", "… per year"), a sessions line ("2 people at once"), an includes line ("Includes Essential and Premium games": the names of every plan with a tier at or below this plan's, joined by ", " and " and "; from the plans list), the existing actions unchanged. The user's plan gets `gf-plan-current` and the text "Current plan". Notices unchanged. |
| Checkout, upgrade, pay, payment, cancel-confirm | `main.gf-narrow` holding one `div.gf-panel`: the page's `h1`, an order summary `dl.gf-summary` where the page has one (checkout: Plan, Billing, Price; upgrade: Plan, Due now; payment: Plan, Status; cancel: Plan, Access until), then the existing text and forms. "Simulation only" lines kept. |
| Account `/account` | `h1`, the notices (grace banner stays in the header), then `div.gf-account` with five `section.gf-panel` (each `aria-labelledby` its `h2`): **Plan** (the existing details list: Username, Email, Region, Role, Plan, Status, period, renewal, access; Cancel, Update payment and the simulated payment method form), **Billing history** (existing table), **Sessions** (`h2` "Sessions"; the existing table and empty text "No active sessions."), **Security** (existing form), **Privacy** (existing consent, export and delete). |
| Profiles `/profiles` | `main.gf-narrow-wide.gf-picker`: centred `h1` "Who's playing?", `ul` of `li` tiles, each the existing POST form whose button holds a 96px avatar (`avatar-lg`) and the name; "Manage profiles" link. |
| Manage profiles `/account/profiles` | Each profile in a `.gf-panel` row; forms unchanged. |
| Favorites `/favorites` | A `div.gf-grid` of cover cards. Available games: `fragments :: cover-card(game, null, null, false, false)` followed by the existing Remove form. Unavailable games: `fragments :: cover-card-gone(title, coverUrl, note)` (new fragment: the same card look, greyed art, no link, note "No longer available") followed by the Remove form. Empty state: "No favorites yet. Use \"Add to favorites\" on any game." plus a link "Browse games" to `/`. |
| History `/history` | Same grid; available games use `cover-card` with note "Last played Dec 7, 2026" then a line "Played 2 times" / "Played once"; unavailable use `cover-card-gone` with note "No longer available" and the same two lines. Empty state: "Nothing played yet." plus "Browse games". `PlayedGame` gains `genres()` (empty list) and `leavingSoon()` (false) so the shared fragment can show it (review: `tierRequired()` dropped, nothing reads it). |
| Play page | `main.gf-narrow` with a `div.gf-panel`: the cover (`playCover`, from `catalogClient.getGame(gameId).coverUrl()`, null when that call fails; then no image), `h1` "Now playing {title}", "Started {HH:mm} UTC", the simulated line, End session, `#heartbeat-status` and the `script` tag with `data-session-id` and `data-interval-seconds` unchanged. Denied view unchanged inside the panel. `SubscriptionPageController` gains `CatalogClient` (constructor, last). |

## Acceptance criteria
- **AC-1** `scripts/verify.sh` passes; every existing flow check unchanged.
- **AC-2** Plans rendering test: three `gf-plan` panels; with a Premium subscription the Premium panel has `gf-plan-current` and "Current plan", Ultimate has "Upgrade to Ultimate", Essential has "Switch at renewal"; "Includes Essential and Premium games" on Premium; prices in the account's currency.
- **AC-3** Account rendering test: the five `h2` headings Plan, Billing history, Sessions, Security, Privacy inside `gf-account`, in that order; "Region" followed by the region value in the text.
- **AC-4** Profiles rendering test: one tile per profile with `avatar-lg` and the name, inside `gf-picker`.
- **AC-5** Favorites rendering test: available favorite as a `gf-card` with a link to its page and a Remove form; unavailable favorite with "No longer available", no link to its page, and a Remove form; empty state text and a "Browse games" link.
- **AC-6** History rendering test: cards with "Last played" and "Played 2 times"; empty state "Nothing played yet." and "Browse games".
- **AC-7** Play page test: the granted page still has `id="heartbeat-status"`, `src="/js/heartbeat.js"`, `data-session-id`, `data-interval-seconds`, "Now playing {title}", "End session", the cover image when `getGame` answers, and no image when it throws.
- **AC-8** No `style=` in plans, checkout, upgrade, pay, payment, cancel-confirm, account, profiles, account-profiles, favorites, history, play.
- **AC-9** Axe gate clean on `/plans` and `/login`; screenshots of `/plans`.
- **AC-10** `docs/STATUS.md` lists these pages under "For Debra to check in a browser".
