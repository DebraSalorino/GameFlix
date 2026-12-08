# Design foundation

## Goal
Give every page the dark GameFlix look in one step by theming what the templates already use,
and remove every outside request. `docs/design/DESIGN.md` is the reference.

## Who it is for
Every visitor; every later UX run, which builds on this stylesheet and layout.

## Behavior
- Bootstrap 5.3.3's CSS is served from `static/css/bootstrap.min.css` (downloaded once from the
  official npm package, licence file beside it). The CDN `<link>` and its integrity attribute go.
- Chakra Petch (600, 700) and Inter (400, 500, 600) are served from `static/fonts/` as woff2
  with their OFL licence files, declared with `@font-face` and `font-display: swap`.
- `<html data-bs-theme="dark">` on every page; `static/css/gameflix.css` defines the design
  values in DESIGN.md as custom properties, maps Bootstrap's variables onto them, and styles:
  body, headings, links, buttons (primary, secondary, danger), forms, tables, alerts as notices,
  panels, badges, the focus outline, avatars (moved out of the inline `<style>`).
- `fragments.html`: new top bar and footer as described in DESIGN.md "Components". Every link
  and form that exists today is still reachable; Account, Profiles, Switch profile, Admin and
  Sign out move into a `<details>` menu under the profile chip. The search box submits `q` to
  `/`. The grace banner becomes a warning notice under the bar with the same text.
- Example: `/login` shows the logo with "FLIX" in `#F4511E`, a centered 440px panel on a
  `#0B0D12` page, a violet "Sign in" button with dark text and a visible focus ring on Tab.
- `scripts/screenshots.sh`: if Google Chrome is installed, saves headless screenshots at
  1440px wide of `/`, `/games/1`, `/plans`, `/login` and `/register` to
  `docs/evidence/screens/<run>/`; if Chrome is missing it says so and exits 0.
- Failure case: a template that still loads anything from another host fails a new test.

## Out of scope
Rebuilding the catalog, game, plans or account page layouts (runs 33 to 36). New data. Any
change to behaviour or wording.

## Constraints
DESIGN.md "Rules for every UX run". Keep every `th:` attribute and learner comment. If a font
or Bootstrap file cannot be downloaded, stop the download attempts after three tries, fall
back as DESIGN.md says and record it. `// SECURITY:` note in `fragments.html`: self-hosting
removes the third-party CDN from the trust chain.

## Depends on
All earlier runs that are done.

## Done when
1. `scripts/verify.sh` passes, with every existing flow check unchanged.
2. A test proves no template contains `http://` or `https://` in a `src`, `href` (other than
   ordinary page links to this site) or `url(` reference: no CDN, no remote fonts or images.
3. `grep -c 'data-bs-theme="dark"'` finds it in the shared head or html of every page (proved
   by a test that renders three different pages).
4. `gameflix.css` defines all twelve named values from DESIGN.md.
5. A frontend test proves the top bar shows Sign in and Register when signed out, and the
   profile chip, Favorites and History when signed in, and "Admin" only for an administrator.
6. If Node is available, the axe scan of the five public pages reports no critical or serious
   violation (colour contrast included); the output is saved as evidence.
7. `scripts/screenshots.sh` runs and its screenshots (or its "Chrome not found" line) are in
   `docs/evidence/screens/30-design-foundation/`.
