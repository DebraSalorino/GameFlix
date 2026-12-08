# Review: 30-design-foundation

Independent review of `git diff main...run/30-design-foundation` against `idea.md`, `spec.md`,
`assumptions.md`, `docs/design/DESIGN.md` and `docs/conventions.md`. Reviewer: Claude Code
(subagent, no memory of the build), 2026-12-08.

## What was checked and holds
- `bootstrap.min.css` is the official file: its SHA-384 is
  `QWTKZyjpPEjISv5WaRU9OFeRpok6YctnYmDr5pNlyT2bRjXh0JMhjY6hW+ALEwIH`, identical to the old CDN
  `integrity` value in main's `fragments.html`. `bootstrap.LICENSE` (MIT), `OFL-ChakraPetch.txt`,
  `OFL-Inter.txt` are present; the five woff2 files are real WOFF2 and are served as `font/woff2`.
- Every link and form in main's header is still in the new header for the same users: Browse (was
  Catalog, A-3), Plans, Register, Sign in (signed out); Favorites, History (signed in); Account,
  Profiles, Sign out (signed in, in the menu); Switch profile (profile selected); Admin (`isAdmin`).
  Sign out is still a `method="post"` form to `/logout`. The grace banner text, `role="status"` and
  the "Update payment" link are byte-for-byte the same.
- `data-bs-theme="dark"` is on the `<html>` of every page template; no template or `gameflix.css`
  rule references another host; the live pages load only `/css/*` and `/fonts/*` from this site
  (the remaining `placehold.co` images are game data, A-2).
- `aria-current="page"` appears on exactly one link (checked live on `/plans`); the attribute is
  dropped when the condition is false. `currentPath` is only compared, never written into the page.
  The top-bar search value is escaped (`?q=<script>x"` renders `&lt;script&gt;x&quot;`).
- Design values: all twelve hex values match DESIGN.md. Contrast spot checks on `#0B0D12`: muted
  `#9AA3B2` 6.9:1 on surface, accent button with dark text 7.1:1, danger outline `#FF8A80` 8.5:1,
  `text-bg-secondary` (text on `#3A4354`) 9:1, `text-bg-warning` dark on `#FFB547`. No remaining
  Bootstrap colour class in the templates is low-contrast (`btn-outline-dark` and `bg-light` were
  the risky ones and are remapped).
- `.btn { display: inline-flex }`: no layout break found. `w-100` buttons still fill; the profile
  picker's `d-flex flex-column` wins by `!important`; `btn-link` next to a submit button lines up;
  `visually-hidden` spans inside buttons keep the accessible name.
- Learner comments kept (run 10, run 16, run 20 and the POST note); new `SECURITY:` note present.
- `./mvnw -B -q test` in `web-frontend`: exit 0. `acceptance.sh`: 15 passed, 0 failed. The A-4
  change to `acceptance.sh` is a genuine SIGPIPE fix and does not weaken the check.

## Findings

### Blocker

1. **The account menu opens off the left edge of a phone screen.**
   `web-frontend/src/main/resources/static/css/gameflix.css:237-268`. At 375px and 320px the
   `<details>` chip wraps onto its own line at the left; `.gf-menu-list` is `position: absolute;
   right: 0; min-width: 200px`, so it extends about 100px to the left of the chip, past the
   viewport, where it cannot be scrolled to. Account, Profiles, Switch profile, Admin and Sign out
   are cut off ("rofile" visible). Reproduced by rendering the signed-in header markup with the
   live CSS in 375px and 320px iframes in headless Chrome. This breaks DESIGN.md rule 5 and the
   idea's "every link and form that exists today is still reachable" on phones.
   Fix (two lines): keep the chip at the right end of whatever line it lands on, which is also what
   DESIGN.md "Top bar" asks for ("on the right"):
   ```css
   .gf-menu,
   .gf-account-links { margin-left: auto; }
   .gf-menu-list { max-width: calc(100vw - 48px); }
   ```
   Then re-check at 320px. Consider adding a 375px screenshot of the open menu as evidence.

### Should-fix

2. **Pagination links have no visible focus outline and are 38px tall.**
   `gameflix.css:149-162` vs Bootstrap's `.page-link:focus{outline:0;box-shadow:0 0 0 .25rem
   rgba(13,110,253,.25)}`. `.page-link:focus` (specificity 0,2,0) beats `a:focus-visible` (0,1,1),
   so on the catalog's Previous/Next the ring is a 25% blue glow that is nearly invisible on
   `#0B0D12` (DESIGN.md rule 4). Fix: add to the Focus outline section
   `.page-link:focus-visible { outline: 2px solid var(--gf-focus); outline-offset: 3px; box-shadow: none; }`
   and in a small Pagination section `.pagination { --bs-pagination-padding-y: 10px; }` (44px).

3. **"Sign in" in the top bar is about 24px tall** (the 44px target rule).
   `gameflix.css:230-232`. Fix: `.gf-account-links a:not(.btn) { display: inline-flex;
   align-items: center; min-height: 44px; }`.

4. **`scripts/screenshots.sh` reports success when the stack is down.**
   `scripts/screenshots.sh:53-58`. Headless Chrome exits 0 on a refused connection and saves a
   picture of its error page; the script prints "saved ..." and exits 0, so stale or broken
   evidence looks valid. Chrome's own messages are also thrown away (`>/dev/null 2>&1`), so a real
   failure under `set -e` exits silently. Fix: before the loop,
   `curl -fsS -o /dev/null "$BASE/" || { echo "Cannot reach $BASE; is the stack running?"; exit 1; }`;
   after each shot, `[ -s "$OUT/$file" ] || { echo "No screenshot for $path"; exit 1; }`; send
   Chrome's stderr to a temp log and print it on failure.

5. **The idea's `/login` example is not built and not recorded.**
   `idea.md` Behavior: "`/login` shows ... a centered 440px panel". `login.html` is still a 32rem
   (512px) container with no panel (see `docs/evidence/screens/30-design-foundation/login.png`),
   and the spec contract silently drops the panel. Either wrap the sign-in and register forms in
   `gf-panel` with `max-width: 440px` (class changes only), or add an assumption A-6 saying the
   panel moves to run 37 ("remaining forms").

6. **The stylesheet's opening comment is not true.** `gameflix.css:9-10` says colours are only
   written in the Design values section, but `#FFFFFF` appears five times (lines 96, 130, 186, 211,
   286, 308), the avatar colours at 467-474 and an RGB triplet at 95. Debra must be able to explain
   every line; a header that the file contradicts is hard to defend on camera. Fix: add
   `--gf-white: #FFFFFF;` to `:root` and use it, and reword to "Colours are written in the Design
   values section, except the eight avatar colours and the RGB copy of --gf-text-2 that Bootstrap
   needs".

### Nits

7. **Card image corners poke out of the 14px card.** `gameflix.css:318-324` sets `border-radius`
   directly, but `.card-img-top` uses `--bs-card-inner-border-radius` (still about 5px). Fix: set
   `--bs-card-border-radius: var(--gf-radius-panel);` on `.card` instead of `border-radius`.

8. **Focused inputs turn blue and darker.** Bootstrap's `.form-control:focus` / `.form-select:focus`
   (0,2,0) switch the background to `--bs-body-bg` and the border to `#86b7fe`, off-palette next to
   the violet outline. Fix: in the Forms section, `.form-control:focus, .form-select:focus {
   background-color: var(--gf-surface); border-color: var(--gf-focus); color: var(--gf-text); }`.
   Mapping `--bs-primary`, `--bs-primary-rgb` and `--bs-focus-ring-color` in the
   `[data-bs-theme="dark"]` block (`gameflix.css:83-103`) would also keep any later `*-primary`
   class on palette.

9. **Explain the success/warning remap.** `gameflix.css:344-346` makes `btn-success` (Pay, Play,
   Publish) and `btn-warning` (Update payment) violet. That is right (DESIGN.md has one primary
   style and the words carry the meaning), but add one comment line saying so; a viewer will ask
   why "Update payment" is no longer yellow.

10. **`screenshots.sh` small items.** Line 51 runs `rm -rf` on a `mktemp -d` folder outside the
    project, which CLAUDE.md's "never `rm -rf` outside this folder" reads literally against; use
    `mktemp -d "$ROOT/work/.chrome-profile.XXXXXX"` (git-ignored) instead. Line 15: reject a slug
    containing `/` or `..` so `docs/evidence/screens/<slug>` cannot point elsewhere.

11. **Test gaps** (the tests do test the spec, not trivially; these are cheap additions).
    `TopBarWebTest.java:164-196`: add the signed-in-without-profile state (summary says
    "Account", no "Switch profile"), assert Favorites and History are absent when signed out, and
    assert `aria-current="page"` sits on the Plans link of `/plans` only.
    `NoOutsideRequestsTest.java:212-226`: resolve each `@font-face` `url(` against `static/css/`
    and assert the file exists, so a typo in a font file name (which would silently fall back to
    `system-ui`) fails a test; optionally also flag `@import` of a remote address.

12. **Edges do not line up.** At 1440px the logo starts at 64px, page content at 72px (Bootstrap
    `.container`) and the footer text at 40px (`gameflix.css:485-495`: padding outside the
    1360px box). Fix: give `.gf-footer` `padding: 24px 0` and `.gf-footer-inner`
    `padding: 0 24px`, the same shape as the top bar.

13. **The chip's accessible name is only the profile name.** `fragments.html:57-64`: a screen
    reader hears "Kid, collapsed" with no hint that it is the account menu. Add
    `<span class="visually-hidden">, account menu</span>` inside the summary (keeps the visible
    name first, so label-in-name still holds).

14. **`.gf-sr-only` duplicates Bootstrap's `.visually-hidden`**, which the templates already use
    (`gameflix.css:500-507`), and lacks `margin:-1px; padding:0; border:0`. Simplest option: use
    `class="visually-hidden"` on the top-search label and delete the helper.

15. **Informational, no change needed.** `bootstrap.min.css` ends with a `sourceMappingURL` to a
    `.map` file that is not shipped (404, only requested when browser developer tools are open,
    same origin). Do not edit the file: it must keep the official hash. `placehold.co` images
    still make every catalog page contact another host until run 32 (A-2); make sure
    `docs/STATUS.md` says so for the demo.

## Verdict
Not ready to merge until finding 1 is fixed: on a phone a signed-in user cannot reach Account or
Sign out. Findings 2 to 6 are small and should go in the same fix commit; 7 to 14 can follow.

## Fixes (Claude Code, after the review)
1. **Blocker, menu off-screen on a phone:** fixed. `.gf-menu` and `.gf-account-links` take
   `margin-left: auto`, the chip does not shrink, the menu list is at most `100vw - 48px`, and
   below 640px the search box moves to its own last line. Rendered in 320, 375 and 700px iframes
   (headless Chrome will not lay out a window narrower than about 500px):
   `docs/evidence/screens/30-design-foundation/menu-at-320-375-700px.png`.
2. **Paging focus and size:** fixed; "Paging" section in `gameflix.css` (themed, 44px,
   `.page-link:focus-visible` outline).
3. **Sign in link 24px:** fixed; the account links are 44px tall.
4. **screenshots.sh on a stopped stack:** fixed; it checks the site with curl first, deletes the
   old file, and reports FAILED (with Chrome's messages) when a PNG is missing or empty; exit 1.
5. **440px panel on /login:** built for `/login` and `/register` (`gf-panel gf-form-panel`);
   the other single-form pages are run 37's.
6. **"Colours only in Design values":** comment corrected; the RGB triplet is commented.
- **Nits:** card corners (`overflow: hidden`); focused inputs keep the surface colour with the
  focus border; comment on `btn-success`/`btn-warning`; slug restricted to `a-z0-9-` and the
  temporary-folder removal guarded with `${profile:?}`; tests added for signed in without a
  profile, Favorites and History hidden when signed out, `aria-current`, and font URLs naming
  real files; the chip has a screen-reader prefix "Account menu:"; `.gf-sr-only` replaced by
  Bootstrap's `.visually-hidden`. Not changed: the footer's edge (the top bar is 1360px wide and
  Bootstrap's `.container` 1320px; run 37's consistency pass), the missing `.map` file
  (editing Bootstrap would break the hash match).
