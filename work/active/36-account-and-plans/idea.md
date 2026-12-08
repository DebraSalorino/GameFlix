# Plans, account and profile pages

## Goal
Bring the pages a subscriber uses into the new design: plans, checkout and payment, account,
profiles, favorites, history and the playing page.

## Who it is for
Signed-in users managing their plan and profiles.

## Behavior
- **Plans:** three panels side by side (stacked on a phone): plan name, monthly and annual
  price in the account's currency, sessions at once, "Includes Essential and Premium games"
  style line; "Current plan" marked on the user's plan; the existing actions (Choose, Upgrade,
  Switch at renewal, Keep my current plan) as the panel's one main button.
- **Checkout, upgrade, pay, payment, cancel confirmation:** a centered panel with an order
  summary (plan, interval, amount) above the existing form; simulated controls keep their
  "Simulation only" label.
- **Account:** panels in two columns: Plan, Billing history (table), Sessions (profile, device,
  started, last seen, End), Security, Privacy. The grace notice appears above the panels.
- **Profiles picker:** centered "Who's playing?" with 96px avatar tiles and names; manage page
  as a list of panels.
- **Favorites and History:** grids of cover cards; unavailable games greyed with "No longer
  available"; an empty state with one line and a link to browse.
- **Playing page:** the game's cover and title, "Now playing", the session start time, End
  session, and the heartbeat status line (the script and its ids unchanged).
- Example: a Premium monthly subscriber in the EU sees the Premium panel marked "Current plan",
  "Upgrade" on Ultimate and "Switch at renewal" on Essential, with prices in EUR.
- Failure cases keep their existing messages, shown as error notices beside the form.

## Out of scope
Any change to plan, billing, session or profile rules. Administrator pages (run 37).

## Constraints
DESIGN.md rules. Do not change any form field name, action URL or message text that a test or
flow check uses. `heartbeat.js` keeps the element ids it reads.

## Depends on
33-catalog-page.

## Done when
1. `scripts/verify.sh` passes with every existing flow check unchanged.
2. A rendering test per page group (plans, account, profiles, favorites) proves the key
   elements are present: three plan panels with the current one marked; the five account
   panel headings; avatar tiles with names; cover cards on favorites.
3. A test proves the playing page still contains the ids `heartbeat.js` uses.
4. Tests prove the empty states of Favorites and History.
5. If Node is available, axe scans of `/plans` and `/login` are clean of critical and serious
   violations.
6. `docs/STATUS.md` lists each of these pages under "For Debra to check in a browser".
