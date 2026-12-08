# Walkthrough: the design foundation (run 30)

`docs/design/DESIGN.md`; D-114, D-117. How a page gets the dark GameFlix look.

| Step | File | What happens |
|---|---|---|
| 1 | any page template, e.g. `login.html` | `<html data-bs-theme="dark">` switches Bootstrap to its dark colours; `th:replace="~{fragments :: head('Sign in')}"` pulls in the shared head. |
| 2 | `fragments.html` `head` | Links `/css/bootstrap.min.css` (Bootstrap 5.3.3, served by this app, the same bytes the CDN served) and then `/css/gameflix.css`. Nothing is loaded from another host (`// SECURITY:` note). |
| 3 | `static/css/gameflix.css` "Fonts" | Five `@font-face` rules load Chakra Petch and Inter from `static/fonts/`; `font-display: swap` shows text at once. |
| 4 | "Design values", "Bootstrap's variables" | The twelve `--gf-*` colours; `--bs-*` variables point at them, so existing Bootstrap classes (forms, tables, `text-muted`) take the theme without template changes. |
| 5 | "Buttons", "Notices", "Forms", "Tables", "Paging" | Bootstrap's classes restyled: primary button in the brand red-orange with dark text (violet until D-128), outline secondary and danger, alerts as bordered dark panels, 44px controls. |
| 6 | `fragments.html` `header` | The top bar. `ServiceErrorHandler` puts `signedIn`, `isAdmin`, `currentProfile`, `graceEndsOn` and `currentPath` in every page's model; `aria-current="page"` marks the link of the page shown. Signed in, the account links sit in a `<details>` menu (no JavaScript). |
| 7 | "Top bar", "Account menu" | `margin-left: auto` keeps the menu at the right end of its line; below 640px the search box takes its own line, so the menu opens inside a phone screen. |

Tests: `NoOutsideRequestsTest` (no remote references, dark theme on every page, design values,
fonts, Bootstrap file), `TopBarWebTest` (signed out, signed in with and without a profile,
administrator, current page). Evidence: `docs/evidence/a11y/30-design-foundation/`,
`docs/evidence/screens/30-design-foundation/`. Screenshots: `scripts/screenshots.sh <run-slug>`.
