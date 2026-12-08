# Plan: 29-follow-ups

1. Acceptance tests (subagent): new `GameServiceTest` methods, `acceptance.sh`. Confirm failing. Commit.
2. Search (item 3): `GameService.searchScore` per-word levels; `docs/SPEC-R2.md` 6.4; flow check
   `/?q=embr+was`; walkthrough `search.md`, KNOWN_LIMITATIONS row, VERIFICATION. Quick verify, commit.
3. Jobs switch (item 2): `compose.yaml` (auth, subscription), `.env.example`, `scripts/make-env.sh`,
   two `application.properties` comments, README table, RUNBOOK. Quick verify, commit.
4. Indexes (item 1): `V8__user_id_indexes.sql`; `subscription-service/schema.sql`. Full verify (the
   stack runs V8). Commit.
5. `scripts/demo-reset.sh`, `java tools/LoadCheck.java` → `docs/evidence/load-check-after-indexes.txt`;
   PERFORMANCE.md "after the indexes" table; TD-28, KNOWN_LIMITATIONS. Commit.
6. Full verify, review, fixes, result, STATUS, CHANGELOG, backlog done, merge.
