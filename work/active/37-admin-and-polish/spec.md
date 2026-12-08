# Spec: 37-admin-and-polish

Traces to `idea.md` (Behavior; Done when 1 to 6), DESIGN.md rules, "Panel", "Tables",
"Page layouts: Sign in, register and other forms".

## Contract
| Part | Shape |
|---|---|
| Rule | Looks and documents only: every form field name, action URL, parameter and message stays. |
| `/admin` | `h1` "Administration", then `div.gf-admin-links`: three `a.gf-panel.gf-admin-link` (the existing three hrefs), each with an `h2` (the existing link text) and one line describing it. |
| Lists (`/admin/games`, `/admin/accounts`) | The table inside `div.gf-table-scroll` (scrolls sideways on a phone); `table.table.gf-table-dense`. |
| `/admin/games/{id}` | `main.gf-narrow-xl` (896px). A head row: the cover (`adminCover`: `CoverResolver.cover(slug, coverImage)`, `alt=""`) beside the title and status line. Status panel: Publish and Back to draft as normal buttons; Archive (`btn-outline-danger`) and the delist form (`btn-danger`) in a separate "Danger zone" block (`div.gf-danger-zone`, h3 "Danger zone"). Details and tier schedule in panels. |
| `/admin/games/new`, `/admin/accounts/{id}` | `main.gf-narrow-wide` / `gf-narrow-xl`; sections as panels; the override form loses its inline style (`gf-form-narrow`, max 512px). |
| Audit `/admin/audit` | `AuditLogMerger.group(rows)` → `List<AuditGroup>`; `AuditGroup(String correlationId, List<AuditRow> rows)` (consecutive rows with the same correlation id; a row without one is its own group). The table keeps the class `audit-same-request` on rows 2+ of a group. Columns: Time (UTC), Service, Actor, Action, Resource, Outcome, Details. One `tbody` per group; a group of 2+ rows starts with `<tr><th scope="rowgroup" colspan="7">Rows from the same request: {id}</th></tr>`. Details cell: `<details><summary>Details</summary>` source address, correlation id, Before, After (escaped text).</details>`. Model gains `groups`; `rows` stays. |
| Remaining pages | login, register, account-recover, account-delete, account-deleted, account-export, export-gone, too-many-attempts, error, profile-delete: `main.gf-narrow` with one `div.gf-panel` holding the content. error.html: h1, one sentence (existing), and its existing "Back to the catalog" link to `/` (wording kept). |
| Consistency | No ` style="` attribute in any template. No hex colour in any template. Every page template (not `fragments.html`, `admin/fields.html`) includes `fragments :: head`, `fragments :: header` and `fragments :: footer`. |
| CSS | Sections "Admin" (`.gf-admin-links` grid, `.gf-admin-link`, `.gf-danger-zone`, `.gf-admin-cover` 120px), "Dense tables" (`.gf-table-dense` 14px cells; `.gf-table-scroll` from run 36 is reused), "Audit" (`.audit-group-head`, `details` summary 44px target), `.gf-narrow-xl` (896px), `.gf-form-narrow` (512px). |
| Documents | README "How it looks" section; AI_DISCLOSURE (mockups by Claude chat, cover art by ChatGPT, catalog data by Claude chat); KNOWN_LIMITATIONS (generated covers; signed-in pages not in the axe scan); CHANGELOG `2.1.0` complete; STATUS browser checklist of every page. |

## Acceptance criteria
- **AC-1** `scripts/verify.sh` passes; every existing flow check unchanged.
- **AC-2** `TemplateConsistencyTest`: no ` style="` in any template; no `#rgb`/`#rrggbb` colour in any template.
- **AC-3** `TemplateConsistencyTest`: every page template includes head, header and footer fragments.
- **AC-4** Audit rendering test: two rows with the same correlation id → one `scope="rowgroup"` heading naming the id, both rows in the same `tbody`, the second with `audit-same-request`; before/after inside `<details>`. `AuditLogMerger.group` unit tests (same id, different ids, null ids).
- **AC-5** `/admin` returns 404 for a USER; for an ADMIN it shows three `gf-admin-link` panels.
- **AC-6** Admin game page: the cover image, a `gf-danger-zone` holding the Archive and Delist buttons, Publish outside it.
- **AC-7** `scripts/screenshots.sh 37-admin-and-polish` evidence; axe gate on `/login` and `/register`.
- **AC-8** `CHANGELOG.md` has `## 2.1.0`; README has "How it looks"; STATUS lists every page for a browser check; AI_DISCLOSURE names ChatGPT for cover art.
