# Walkthrough: plans, account and profile pages (run 36; DESIGN.md "Page layouts")

Run 36 changes how the subscriber pages look, not what they do: every form, field name, action
address and message is the same as before, so the flow checks did not change.

## 1. Plans (`/plans`, `SubscriptionPageController.plans`)
Three `section.gf-panel.gf-plan` in `div.gf-plans` (one column under 768px). Each has the name,
both prices, "N people at once" and a line from `includesLines(plans)`: a plan includes its own
tier and every lower one ("Includes Essential and Premium games"; `joinNames` writes "A, B and
C"). The user's plan gets `gf-plan-current` (brand-colour border, D-128) and a "Current plan" badge. The
action (Choose, Upgrade, Switch at renewal) sits at the bottom of the panel (`margin-top: auto`)
so the three buttons line up.

## 2. Checkout, upgrade, pay, payment, cancel
`main.gf-narrow` (640px, centred) holds one panel: the h1, an order summary (`dl.gf-summary`:
Plan, Billing, Price / Due now / Status / Access until), then the unchanged text and forms.

## 3. Account (`/account`)
The notices first, then `div.gf-account` (two columns, one under 900px) with five panels, each a
`section` named by its `h2`: Plan (the details list and the plan's actions), Billing history,
Sessions, Security, Privacy. Tables scroll inside their panel on a phone.

## 4. Profiles
`/profiles`: centred "Who's playing?" with one POST form per profile; the button is a tile with
a 96px avatar and the name. `/account/profiles`: each profile in a panel.

## 5. Favorites and history
A `gf-grid` of run 33's `cover-card`. A game that has left the catalog uses the new
`cover-card-gone(title, coverUrl, note)` fragment: greyed art, the title without a link, "No
longer available". The cards sit inside `th:block th:if` because `th:replace` runs before `th:if`
on the same element. History entries have no genre or leaving date, so `PlayedGame.genres()` and
`leavingSoon()` give the card empty answers. Empty states link to "Browse
games".

## 6. Playing page
A narrow panel with the game's cover (`playCover`: one Catalog call; no picture if it fails),
"Now playing {title}", "Started 14:05 UTC", End session, and `#heartbeat-status` plus the script
tag with `data-session-id` and `data-interval-seconds`, which `heartbeat.js` reads.

## Tests
`SubscriberPagesDesignTest` (10), `PlayPageDesignTest` (2), `SubscriberTemplateFilesTest` (no
`style=`), `work/done/36-account-and-plans/acceptance.sh`, axe on `/plans` and `/login`.
