# Review: 37-admin-and-polish

Independent review of `git diff main..HEAD` on `run/37-admin-and-polish` (commits 42a83e6,
92c9e30). Read against CLAUDE.md, docs/conventions.md, docs/design/DESIGN.md and this run's
idea.md, spec.md and assumptions.md. Only GET requests were made against the running stack. I
did not run verify.sh.

## Verdict

**Accept after the should-fix items.** No blockers. Every form field name, action URL, hidden
`status` value, parameter and message text in the changed templates matches `main`.
`scripts/flow-check.sh` posts `status=PUBLISHED|ARCHIVED`, the tier-schedule form and the
`/admin/tier-schedule/{id}/delete` link, and all of these are unchanged. The `<div>`/`<section>`
open and close counts balance in all 15 changed templates. Each new `gf-table-scroll` wrapper
on `admin/account.html` carries the `th:unless` that used to sit on the `<table>`, and closes
before the overrides `<form>`, which stays outside it. The delist confirmation checkbox is still
inside the delist form. `colspan="7"` matches the seven `<th scope="col">`. The heading and the
details values use `th:text`, so they are escaped. A null-id group never gets a heading, because
`group` never merges null ids, so `size() > 1` implies the id is not null. `adminCover` handles a
null game, and `CoverResolver.cover` handles null slug and cover values. The "Human-written:"
check is clean: there are no `Human-written:` commits, `auth-service/README.md` (D-61) is not in
the diff, and none of the edited documents has a human-written section. The README "How it
looks" claims are accurate:
- `DataSeeder` returns when `gameRepository.count() > 0`.
- `import-covers.sh` reads `cover-originals/` (git-ignored), takes files named by slug, crops
  to 3:4, outputs 600x800 and writes to `static/covers/`.
- There are two mockups and 10 cover JPEGs.

## Findings

1. **should-fix**: `web-frontend/src/test/java/com/gameflix/web/TemplateConsistencyTest.java:45-46, 125`.
   The AC-3 head check cannot fail on its own. `"fragments :: head"` is a prefix of
   `"fragments :: header"`, so `template.contains("fragments :: head")` is true for any template
   that includes only the header. A page that loses its `<head th:replace=...>` still passes.
   *Fix:* check for `"fragments :: head("` (the head fragment always takes the title argument),
   or use a pattern such as `fragments :: head\b(?!er)`. Add one line to
   `hexPattern_findsColoursOnly`, or a small sibling test, proving that a header-only sample is
   reported as missing the head.

2. **should-fix**: `web-frontend/src/main/resources/static/css/gameflix.css:1192-1198`
   (`.gf-table-dense summary { display: flex; ... }`). `display: flex` on a `<summary>` removes
   its `list-item` display, and with it the disclosure triangle (`::marker`) in Chrome and
   Firefox. The audit "Details" toggle then shows no open or closed state: it reads as plain
   accent text, and nothing tells a sighted user it can be expanded. `.gf-menu > summary` solved
   the same problem with a `::after` chevron (lines 267-274). *Fix:* either keep
   `display: list-item` and get the 44px target with `padding-block` / `line-height`, or copy the
   `.gf-menu` pattern (`list-style: none`, hide `::-webkit-details-marker`, a `::after` "\25BE"
   that rotates or changes with `details[open]`).

3. **should-fix**: `docs/STATUS.md:126-136` (checklist item 3). The idea says the browser
   checklist covers *every page*, and spec AC-8 says STATUS "lists every page". Four pages this
   run restyled are missing: `account-deleted` (after deleting an account), `export-gone` (an
   export link used twice), `too-many-attempts` (the sign-in limit) and `profile-delete`
   (`/account/profiles/{id}/delete`). The 500 error page is also missing, as distinct from the
   404. Line 8 still says "runs 30 to 36 done"; the records step may update this. *Fix:* add the
   five pages to item 3, each with how to reach it. Update the "Last updated" line when the run
   closes.

4. **should-fix**: `docs/AI_DISCLOSURE.md:11-13`. The new rows say what Claude (chat) and
   ChatGPT did for release 2.1, but no row says that **Claude Code** wrote the release 2.1 code
   (runs 30 to 37, prompt P-11). The only Claude Code row covers "The 28 backlog runs ...
   prompts P-05 to P-09". A grader reading the table could think the redesign code is not
   AI-written. *Fix:* extend the release 2 row, or add a row "Claude Code, release 2.1: backlog
   runs 30 to 37 (prompt P-11, 2026-12-08), same protocol; the code, CSS, scripts and documents
   of the redesign".

5. **nit**: `docs/KNOWN_LIMITATIONS.md:32` and `:34`. The new row ("The axe accessibility scan
   covers public pages only ...") repeats the existing CI row two lines below ("The
   accessibility gate scans five public pages only; signed-in and administrator pages are not
   scanned"). *Fix:* merge them into one row, or reword the new one so that it only adds the
   "checked by tests; see Debra's browser check" note.

6. **nit**: `web-frontend/src/main/resources/templates/admin/audit.html:58` and
   `AdminAuditPagesWebTest.java:304`. The "same request" badge now sits inside the collapsed
   `<details>`, so it is invisible until the row is opened. The `audit-same-request` class has
   no CSS rule, so the group heading row is now the only visible marker. That is enough, and the
   heading is better for screen readers. However:
   - The badge is now redundant, and a reader of the code may wonder why it is hidden.
   - The existing assertion `html.contains("same request")` is now always true: both the caption
     ("Rows from the same request are grouped ...") and the heading contain the phrase. The
     assertion no longer tests the badge.

   *Fix:* either drop the badge and change the old test to assert the `scope="rowgroup"`
   heading, or keep the badge and assert the badge markup (`class="gf-badge"` ... `same
   request</span>`).

7. **nit**: `web-frontend/src/main/resources/static/css/gameflix.css:403-404` vs
   `templates/admin/game.html:56,64`. `btn-danger` and `btn-outline-danger` share one rule (both
   are outlines, as DESIGN.md "Buttons" requires). Changing Delist from `btn-outline-danger` to
   `btn-danger` therefore changes nothing on screen. The walkthrough and spec present the two as
   different (Archive "outline-danger", Delist "danger"), which Debra could repeat on camera
   incorrectly. *Fix:* say in the walkthrough that both look the same by design and that the
   separation comes from the "Danger zone" block, or revert Delist to `btn-outline-danger`.

8. **nit**: `gameflix.css:1152` (`.gf-admin-link h2`) and `:1197` (`.gf-table-dense summary`)
   use `--gf-accent` as a **text** colour. DESIGN.md line 44 limits the accent to primary
   buttons and the active nav underline; these are the only two places where it colours text.
   Contrast is fine (about 6.4:1 on `--gf-surface`), so this is about the design's rules, not
   accessibility. *Fix:* use `--gf-text` or `--gf-text-2` for the headings and summary, or
   record the exception in a D-entry.

9. **nit**: `gameflix.css:1181`. `padding: 6px 8px`: 6px is not on the DESIGN.md spacing scale
   (4, 8, 12, 16, 24, 32, 48). *Fix:* use `4px 8px` or `8px`.

10. **nit**: `AdminAuditPageController.java:127` / `AuditLogMerger.java:72`. `group` is
    `static` on a `@Component` whose `merge` is an instance method called through the injected
    `auditLogMerger`. The same controller method calls one method as `auditLogMerger.merge(...)`
    and the other as `AuditLogMerger.group(...)`. A student may be asked why they differ.
    *Fix:* make `group` an instance method called as `auditLogMerger.group(rows)`, or add one
    comment ("static: it uses no state"). Two smaller points:
    - The record `AuditGroup` receives a list that `group` keeps appending to after the record
      is built (line 84). This is correct, but a one-line comment would help a learner.
    - `group` repeats the "same id as the row above" rule that `merge` already computed. Using
      `row.sameRequestAsPrevious()` to decide "join the group" would keep the two rules from
      drifting apart.

11. **nit**: `CHANGELOG.md:7-9`. There is a blank line between the run 37 bullet and the run 36
    bullet, which makes the list "loose". The run 37 bullet also credits run 37 with putting
    sign-in and register in a centred panel, but `login.html` and `register.html` were already
    `gf-form-panel` before this run and are not in the diff. *Fix:* remove the blank line, and
    name only the pages this run changed (recover, delete, deleted, export, export-gone,
    too-many-attempts, profile-delete, error).

12. **nit**: `TemplateConsistencyTest.java:33,38`. The patterns miss some cases. None of them
    exist in the templates today:
    - The style check (`\sstyle="`) misses `style='...'` and `style = "`, and it also matches
      text inside HTML comments.
    - The hex check misses 4- and 8-digit colours (`#rgba`, `#rrggbbaa`) and `rgb()`/`hsl()`/named
      colours.

    The spec only asks for `#rgb`/`#rrggbb`, so this is acceptable. *Fix (optional):*
    `\sstyle\s*=\s*["']` and `{3,4}|{6}|{8}` digit counts, and say so in the Javadoc.

13. **nit**: `error.html` / the live 404 (`GET /nope-xyz` returns 404 with "Sorry" and
    "Something went wrong. Please try again."). The idea wants the 404 to have "a clear title,
    one sentence". The wording rule (A-1, "Changing any rule or message" out of scope) correctly
    kept the text. Even so, a 404 that says "Something went wrong. Please try again." is
    misleading on video. *Fix:* none in this run. Record it in `KNOWN_LIMITATIONS.md` or as a
    follow-up so that it is a known choice.

14. **nit**: `admin/account.html:74,93` (invoices and sessions tables). These tables contain no
    focusable element. When they overflow inside `gf-table-scroll` on a phone, browsers older
    than Chrome 130 give no keyboard way to scroll them (axe rule `scrollable-region-focusable`).
    The admin games, accounts and audit tables have links or summaries, so they are fine.
    *Fix (optional):* `tabindex="0"` plus `role="region"` and an `aria-label` on those two
    wrappers, or accept it, since the pages are not in the axe scan.

## Checked and fine
- `admin/index.html`: the three hrefs are unchanged; the old link text is now the `h2`.
  `a:focus-visible` covers the panel links, and `overflow: hidden` on `.gf-panel` does not clip
  the element's own outline.
- `admin/game.html`: the Publish and Back to draft forms are unchanged. The Archive form keeps
  `status=ARCHIVED`. The delist form keeps `name="confirm" value="yes"`, the label text and the
  explanatory sentence. The heading order (h1, then h2 Status, then h3 Danger zone) is valid.
- `admin/game-form.html` and the eight narrow pages: every closing `</div>` is placed before
  `</main>`, and the forms, alerts and links are unchanged.
- `admin/games.html`, `admin/accounts.html`: the wrappers balance, and the accounts wrapper
  keeps the old `th:unless`.
- `AuditLogMerger.group` matches the spec: consecutive same-id rows form one group, a null id
  is always alone, and an empty input gives an empty list. The unit tests cover all three cases
  and the empty case. The web tests check one tbody per group, the heading text and details
  containment.
- The CSS uses design variables only. 120px cover, 896px and 512px widths match the spec.
- The new Java follows the house style: Javadoc and learner comments, no `var`, no stream
  chains.

## Fixes (Claude Code, after the review)
1. **Head check:** `TemplateConsistencyTest` looks for `fragments :: head(`.
2. **Details toggle:** `summary` keeps `display: list-item` (the triangle shows open or closed)
   with 12px padding for a 44px target.
3. **STATUS checklist:** names every page, including the deleted, export-gone, please-wait,
   profile-delete and error pages; "Last updated" says runs 30 to 37.
4. **AI_DISCLOSURE:** a row for Claude Code's release 2.1 runs (P-11).
- **Nits fixed:** one accessibility-scan row in KNOWN_LIMITATIONS (the existing one, updated);
  the "same request" badge is back in the visible Time cell; the walkthrough says both danger
  buttons look the same; admin link headings use the text colour; 8px cell padding; a comment
  on why `group` is static; CHANGELOG blank line and credit fixed; the error page's general
  sentence is a known limitation. **Left:** single-quoted styles and 4/8-digit colours in the
  test pattern (none exist; the templates use double quotes); keyboard scrolling of the two
  admin tables (modern browsers make scroll boxes focusable).
