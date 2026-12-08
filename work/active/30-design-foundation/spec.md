# Spec: 30-design-foundation

Traces to `idea.md` (Behavior, Done when 1 to 7) and `docs/design/DESIGN.md`; D-114, D-117.

## Contract
| Part | Shape |
|---|---|
| Bootstrap | `web-frontend/src/main/resources/static/css/bootstrap.min.css` from the npm package `bootstrap@5.3.3` (unchanged: its SHA-384 equals the old CDN `integrity` value), `static/css/bootstrap.LICENSE` beside it. `fragments.html` links `/css/bootstrap.min.css` then `/css/gameflix.css`; the CDN `<link>` is gone. |
| Fonts | `static/fonts/`: `chakra-petch-latin-600-normal.woff2`, `chakra-petch-latin-700-normal.woff2`, `inter-latin-400-normal.woff2`, `inter-latin-500-normal.woff2`, `inter-latin-600-normal.woff2` (from `@fontsource/*` 5.x), `OFL-ChakraPetch.txt`, `OFL-Inter.txt`. `gameflix.css` declares five `@font-face` rules with `font-display: swap`. |
| Theme | Every page template's `<html>` has `data-bs-theme="dark"`. `static/css/gameflix.css`: one file, a commented section per component; `:root` defines the twelve DESIGN.md values `--gf-bg`, `--gf-surface`, `--gf-border`, `--gf-text`, `--gf-text-2`, `--gf-muted`, `--gf-accent`, `--gf-focus`, `--gf-brand`, `--gf-warn`, `--gf-ok`, `--gf-danger` with DESIGN.md's hex values, and maps Bootstrap's `--bs-*` variables onto them; styles body, headings, links, buttons, forms, tables, alerts, panels, badges, focus outline and avatars. The inline `<style>` in `fragments.html` is removed (avatars move to `gameflix.css`, same eight colours). |
| Top bar | `fragments.html` `header`: logo `GAME` + `FLIX` (the second in a `span` with class `gf-logo-flix`, coloured `--gf-brand`), linking `/`; links Browse (`/`), Plans (`/plans`), and when signed in Favorites and History; a search form `GET /` with an input named `q` and a label; signed out: Sign in and Register links; signed in: a `<details>` menu whose `<summary>` is the profile chip (avatar + profile name when a profile is selected, otherwise "Account"), containing Account, Profiles, Switch profile (when a profile is selected), Admin (administrators only) and the Sign out POST form. The grace banner keeps its exact text and "Update payment" link, as a warning notice under the bar. |
| Footer | Same text as today, restyled. |
| Screenshots | `scripts/screenshots.sh [run-slug]`: finds Google Chrome (macOS app path or `google-chrome`/`chromium` on PATH); if none, prints `Chrome not found; no screenshots taken.` and exits 0; otherwise saves `home.png`, `game-1.png`, `plans.png`, `login.png`, `register.png` at 1440 by 1000 for `/`, `/games/1`, `/plans`, `/login`, `/register` of `${BASE_URL:-http://localhost:8081}` into `docs/evidence/screens/<run-slug>/` (default slug `30-design-foundation`). |

Behaviour, routes, messages and every flow-checked wording are unchanged ("Sign in", "Register",
"Sign out", "Switch profile", "Update payment").

## Acceptance criteria
- **AC-1** `scripts/verify.sh` passes; `scripts/flow-check.sh` is unchanged except for added checks.
- **AC-2** A test reads every template under `templates/` and fails if any `src=`, `href=`,
  `th:src`, `th:href` value or `url(` reference (in templates and in `static/css/gameflix.css`)
  starts with `http://`, `https://` or `//` (the `xmlns:th` namespace declaration is not a
  reference). The CDN host `cdn.jsdelivr.net` appears nowhere under `templates/`.
- **AC-3** Rendering tests of three different pages (`/login`, `/register`, `/plans`) find
  `data-bs-theme="dark"`, a stylesheet link to `/css/bootstrap.min.css` and one to `/css/gameflix.css`;
  and every file in `templates/` except `fragments.html` and `admin/fields.html` has
  `data-bs-theme="dark"` on its `<html>` tag.
- **AC-4** `static/css/gameflix.css` defines all twelve named values with DESIGN.md's hex values
  (case-insensitive), has five `@font-face` rules each with `font-display: swap`, and defines
  `.avatar-1` to `.avatar-8`; the five woff2 files and two OFL licence files exist and are
  non-empty; `static/css/bootstrap.min.css` starts with the Bootstrap v5.3.3 banner and
  `static/css/bootstrap.LICENSE` exists.
- **AC-5** Top bar tests: signed out → "Sign in" and "Register" links, no "Sign out", no
  `<details`; signed in with a selected profile (not admin) → the profile name inside a
  `<summary>`, links to `/favorites`, `/history`, `/account`, `/account/profiles`, "Switch profile",
  a POST form to `/logout`, no link to `/admin`; signed in as administrator → a link to `/admin`
  with text "Admin". Every state has the logo with `gf-logo-flix` and a GET search form to `/`
  with an input named `q` that has a label.
- **AC-6** If `npx` is available, the axe scan (run 26's command, `scripts/a11y-gate.sh`) of
  `/`, `/login`, `/register`, `/plans` and `/games/1` reports no critical or serious violation;
  output saved under `docs/evidence/a11y/30-design-foundation/`.
- **AC-7** `scripts/screenshots.sh` exists, is executable, exits 0 when Chrome is missing (tested
  with `PATH` stripped and a non-existent app path override `CHROME_APP`), and this run's
  screenshots (or the "Chrome not found" line) are in `docs/evidence/screens/30-design-foundation/`.
- **AC-8** `fragments.html` has a `SECURITY:` comment about self-hosting removing the CDN from
  the trust chain; `gameflix.css` has a comment heading per component section.
