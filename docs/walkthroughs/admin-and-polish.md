# Walkthrough: administrator pages and the last polish (run 37)

## 1. `/admin` and the lists
`admin/index.html` shows three `a.gf-panel.gf-admin-link`: the whole panel is the link, with an
`h2` and one line. `/admin/games` and `/admin/accounts` put their tables in `div.gf-table-scroll`
(run 36's sideways scroll box) with `gf-table-dense` (14px cells).

## 2. A game (`/admin/games/{id}`)
`AdminPageController.addGameModel` adds `adminCover` (`CoverResolver.cover(slug, coverImage)`),
shown beside the title. Publish and Back to draft stay together; Archive and the delist form
(with its confirmation box) sit in `div.gf-danger-zone` under a red line and the h3 "Danger
zone". Both are danger buttons (`btn-outline-danger`, `btn-danger`; the theme draws them the
same way). Details and the tier schedule are panels.

## 3. The audit log
`AuditLogMerger.group(rows)` walks the page's rows once: a row with the same correlation id as
the group being built joins it, any other row starts a new `AuditGroup` (a row without an id is
always alone). The table has one `tbody` per group; a group of two or more rows starts with
`<th scope="rowgroup">Rows from the same request: {id}</th>`. Each row shows time, service,
actor, action, resource and outcome; source address, correlation id, before and after are in a
`<details>` element (no JavaScript; `th:text` escapes the values).

## 4. The remaining pages and the consistency checks
Recover, delete, deleted, export, export-gone, too-many-attempts, profile-delete and error sit in
`main.gf-narrow` with one panel. `TemplateConsistencyTest` reads every template: no `style="`, no
hex colour, and every page includes the shared head, top bar and footer.

## Tests
`TemplateConsistencyTest`, `AuditLogMergerGroupTest`, `AdminAuditGroupingWebTest`,
`AdminDesignWebTest`, `work/done/37-admin-and-polish/acceptance.sh`, axe on `/login` and
`/register`.
