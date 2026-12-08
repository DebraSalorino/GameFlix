# Spec: 29-follow-ups

Traces to `idea.md` items 1 to 3; D-111, D-112, D-113.

## Contract

| Item | Shape |
|---|---|
| 1. Indexes | Only Subscription needs one: every other `user_id` column already leads an index (checked in `information_schema` on 2026-12-07: auth `data_export`, `profile`, `refresh_token`; catalog `favorite`, `play_history`; subscription `entitlement_override`, `invoice`). New `subscription-service/src/main/resources/db/migration/V8__user_id_indexes.sql`: `CREATE INDEX ix_play_session_user_ended ON play_session (user_id, ended_at)` (serves `findByUserIdAndEndedAtIsNull...` and `findByUserIdOrderBy...`) and `CREATE INDEX ix_subscription_user_status ON subscription (user_id, status)` (serves `findByUserIdAndStatus`, `findByUserIdOrderByIdDesc`). `subscription-service/schema.sql` regenerated. No committed migration edited. |
| 1. Measurement | `scripts/demo-reset.sh`, then `java tools/LoadCheck.java`; output saved as `docs/evidence/load-check-after-indexes.txt`; `docs/PERFORMANCE.md` gets an "After the indexes (run 29)" table with the new numbers beside the old ones for all five thresholds. |
| 2. Jobs switch | `compose.yaml`: `GAMEFLIX_JOBS_ENABLED: ${GAMEFLIX_JOBS_ENABLED:-true}` in `auth-service` (AccountDeletionJob) and `subscription-service` (LifecycleJob) only (Catalog has no job). `.env.example`: `GAMEFLIX_JOBS_ENABLED=true` with a comment saying why `.env` should not keep it. `scripts/make-env.sh` does not write it (review finding 1, assumptions.md A-1). Both `application.properties` comments state what really happens. README variables table and RUNBOOK jobs-switch section updated. |
| 3. Search | `GameService.searchScore`: 4 and 3 unchanged (whole query). Otherwise each query word gets its own level: 2 if it is the start of some title word, else 1 if within its allowed edit distance of some title word, else 0. Any word at 0 → score 0. Otherwise the score is the lowest word level (2 when every word is a word start, 1 when at least one needed a typo). `docs/SPEC-R2.md` 6.4 rows 2 and 1 reworded to say so, naming D-113. |

## Acceptance criteria
- **AC-1** `searchScore("Ember Wastes Run", "embr was")` is 1; `GET /api/v1/games?q=embr+was` lists Ember Wastes Run (unit test, and a flow check on the page `/?q=embr+was`).
- **AC-2** Mixed per word: `"was embr"` → 1; `"was ru"` → 2 (unchanged); `"embr xyz"` → 0 (one word matches nothing); `"sun was"` → 0 ("sun" is 3 letters, no typo allowed). All existing search tests still pass unchanged.
- **AC-3** V8 exists, only creates the two indexes, and after the stack starts `information_schema.STATISTICS` shows `ix_play_session_user_ended` (user_id, ended_at) and `ix_subscription_user_status` (user_id, status); every `user_id` column in the three schemas now leads an index.
- **AC-4** `compose.yaml` passes `GAMEFLIX_JOBS_ENABLED` with default `true` to auth and subscription and not to catalog or web; `.env.example` has it with a comment; neither `application.properties` comment claims more than Compose does; `docker compose exec subscription-service printenv GAMEFLIX_JOBS_ENABLED` prints `true`.
- **AC-5** `docs/PERFORMANCE.md` shows, for each of the five thresholds, the run 27 value and the run 29 value; `docs/evidence/load-check-after-indexes.txt` exists and its five lines match the table.
- **AC-6** `docs/SPEC-R2.md` 6.4 says each word may match by word start or by typo on its own and the score is the lowest level any word needed; KNOWN_LIMITATIONS no longer says "embr was" finds nothing.
- **AC-7** `DECISION_LOG.md` has D-111, D-112, D-113, each "Debra (on Claude (chat)'s recommendation)"; `work/backlog.md` has run 29.
- **AC-8** `scripts/verify.sh` passes (full); the earlier runs' acceptance scripts still pass.
