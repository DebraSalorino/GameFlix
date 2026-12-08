# Administrator pages, remaining pages and documents

## Goal
Finish the redesign: administrator pages, the remaining forms and error pages, one consistency
pass, and the documents.

## Who it is for
The administrator; Debra preparing the video.

## Behavior
- **Administrator pages:** the top bar shows an "Admin" label; `/admin` is a set of link
  panels; game and account lists are dense themed tables that scroll inside their own box on a
  phone; forms sit in panels with the existing fields; the game page shows the game's cover;
  Publish, Archive and Delist are clearly separated, with Delist and Archive as danger buttons.
- **Audit viewer:** readable rows: time, service, actor, action, resource and outcome on one
  line, before and after values in a `<details>` element, rows sharing a correlation id
  grouped under one heading.
- **Remaining pages:** sign in, register, recover, delete, deleted, export, export-gone,
  too-many-attempts and error use the centered panel; the 404 and error pages have a clear
  title, one sentence and a link back to browse.
- **Consistency pass:** every template uses the shared head, top bar and footer; no inline
  `style` attribute remains except where a value is data (an avatar colour class is not
  inline style); no template uses a colour outside the design values.
- **Documents:** `README.md` (a "How it looks" section naming the design file, the cover
  import command and the reset needed for the 100 games); `docs/AI_DISCLOSURE.md` (mockups by
  Claude (chat), cover art by ChatGPT, catalog data by Claude (chat)); `docs/KNOWN_LIMITATIONS.md`
  (games without covers use generated art; signed-in pages are not in the axe scan);
  `CHANGELOG.md` section `2.1.0`; walkthrough `docs/walkthroughs/cover-art.md` and
  `access-check.md`; `docs/STATUS.md` rewritten with a browser checklist of every page.
- Failure case: a non-administrator still gets the 404 page on every `/admin` route.

## Out of scope
New features. Changing any rule or message.

## Constraints
DESIGN.md rules. Debra's "Human-written:" sections are not edited (D-61).

## Depends on
35-game-page, 36-account-and-plans.

## Done when
1. `scripts/verify.sh` passes with every existing flow check unchanged.
2. A test scans all templates and fails on an inline `style=` attribute or a hex colour that
   is not a design value.
3. A test proves every template includes the shared head, top bar and footer fragments.
4. Rendering tests: the audit page groups two rows with the same correlation id; `/admin`
   is 404 for a USER.
5. `scripts/screenshots.sh` for the five public pages saved under
   `docs/evidence/screens/37-admin-and-polish/`.
6. `CHANGELOG.md` has a `2.1.0` heading and `docs/STATUS.md` lists every page for a browser
   check.
