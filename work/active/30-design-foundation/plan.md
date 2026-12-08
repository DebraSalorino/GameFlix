# Plan: 30-design-foundation

1. Acceptance tests (subagent): `NoOutsideRequestsTest`, `TopBarWebTest`, `acceptance.sh`. Commit.
2. Static files: `static/css/bootstrap.min.css` + `bootstrap.LICENSE` (npm `bootstrap@5.3.3`),
   `static/fonts/*.woff2` + OFL files (`@fontsource/*`), `static/css/gameflix.css`.
3. `fragments.html`: head (local stylesheets, SECURITY note), top bar, account menu, grace
   notice, footer. `ServiceErrorHandler`: `currentPath` model attribute for `aria-current`.
4. Every page template: `data-bs-theme="dark"` on `<html>`.
5. Quick verify, commit. `scripts/screenshots.sh`; rebuild the stack; screenshots; axe scan
   evidence. Full verify, review, records, merge.
