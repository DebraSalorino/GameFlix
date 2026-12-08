# Plan: 32-cover-art

1. Acceptance tests (subagent). Commit.
2. `scripts/import-covers.sh`; run it on `cover-originals/` → `static/covers/*.jpg`; evidence.
3. `CoverResolver`, `CoverController`; web `GameSummary.slug`; templates (index, game,
   favorites, history) use `@coverResolver` and alt "<title> cover".
4. `docs/AI_DISCLOSURE.md` cover-art section; flow checks; quick verify, commit; full verify;
   review; records; merge.
