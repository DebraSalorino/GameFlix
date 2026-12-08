# Result: 30-design-foundation

**Status:** done, 2026-12-08. D-114, D-117; D-121 (Claude Code, pending review).

**Built:** `static/css/bootstrap.min.css` (npm `bootstrap@5.3.3`; SHA-384 equal to the old CDN
`integrity` value) with its licence; Chakra Petch 600/700 and Inter 400/500/600 woff2 with OFL
licences (`@fontsource/*` 5.3.1); `static/css/gameflix.css` (twelve design values, Bootstrap
variables mapped, sections per component); `data-bs-theme="dark"` on all 31 page templates; the
new top bar (logo, Browse / Favorites / History / Plans with `aria-current`, "Quick search",
Sign in / Register or the account menu in a `<details>`), the grace notice and footer; sign in
and register as a centered 440px panel; `ServiceErrorHandler.currentPath`;
`scripts/screenshots.sh`.

**Verify:** full `scripts/verify.sh` PASS (flow check 146 of 146, unchanged); web tests 289
(268 + 21 new); `acceptance.sh` 15 of 15; axe: no critical, serious or other violation on the
five public pages (`docs/evidence/a11y/30-design-foundation/`); screenshots in
`docs/evidence/screens/30-design-foundation/`.

**Review:** 1 blocker (the menu opened off-screen on a phone), 5 should-fix, 8 nits; all fixed
except the footer edge and Bootstrap's missing `.map` file (`review.md`).

**Known gaps:** placehold.co images until run 32 (A-2); plan name not in the chip (A-1, D-121);
other single-form pages get the centered panel in run 37.

**Other ideas (not built):** a light theme toggle; self-hosting Bootstrap's `.map` for developers.
