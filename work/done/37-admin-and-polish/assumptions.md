# Assumptions: 37-admin-and-polish

- **A-1 (wording kept):** the error and too-many-attempts pages keep "Back to the catalog" (the
  idea says "a link back to browse"; changing the text would break the wording rule).
- **A-2 (hex colours):** no hex colour at all in templates (the spec's stricter reading of the
  idea's "not a design value"); colours live only in `gameflix.css`.
- **A-3 (audit table):** the audit page stays a table (existing tests read `<tr>` rows); a
  request's rows share a `tbody` with a heading row (`th scope="rowgroup"`), which screen
  readers announce as the group's heading.
- **A-4 (Archive):** Archive moved into the "Danger zone" with Delist as the idea asks; "Back to
  draft" stays beside Publish.
- **A-5 (Admin label):** the top bar already shows "Admin" for an administrator (run 20); kept.
- **A-6 (documents):** walkthroughs `cover-art.md` and `access-check.md` already exist (runs 32,
  34); the final `docs/STATUS.md` rewrite closes the backlog.
