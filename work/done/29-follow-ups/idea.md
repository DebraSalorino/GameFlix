# Follow-ups after release 2 (Debra, prompt P-10)

Debra's three follow-ups, decided on Claude (chat)'s recommendation (D-111 to D-113):

1. Add the missing `user_id` indexes with a Flyway migration in each service that needs one. Then
   run `scripts/demo-reset.sh`, rerun `tools/LoadCheck.java` and add the new numbers to
   `docs/PERFORMANCE.md` beside the old ones.
2. Pass `GAMEFLIX_JOBS_ENABLED` through `compose.yaml` to the services that have jobs, default
   true, add it to `.env.example`, and correct the two settings-file comments.
3. Search: each query word may match by word start or by typo on its own. A game matches when every
   query word matches some title word; its score is the lowest level any word needed. "embr was"
   must find Ember Wastes Run. Update `docs/SPEC-R2.md` section 6.4 to say so.

## Depends on
Runs 01 to 28.
