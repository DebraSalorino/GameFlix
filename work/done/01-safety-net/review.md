# Review: 01-safety-net

Independent review of `git diff 8556170...HEAD` (HEAD `09fb699`; no uncommitted changes) against
`spec.md` and `idea.md`, with `docs/conventions.md` as the house rules. Reviewer date: 2026-12-07.

## What I verified
- AC-1: `git ls-remote --tags origin v1.0-demo` gives `98aba9c` (an annotated tag object); locally
  `v1.0-demo^{}` peels to `8556170c00ff...`, the pre-run commit. Pass.
- AC-2: `scripts/flow-check.sh` is executable (`-rwxr-xr-x`), uses only bash, curl, sed, grep, tr,
  head, date, mktemp; `BASE="${WEB_BASE_URL:-http://localhost:8081}"` (line 21); it never stops
  or starts containers. Pass.
- AC-3 / AC-4: ran it once against http://localhost:8081: `TOTAL: 46 passed, 0 failed`, exit 0.
  Covers `flow_<timestamp>`, a 12-character password, region EU, sign in, browse, filter, game
  page, Premium monthly, acknowledgement, Pay, tier-1 play ("Now playing Lantern Moth
  Puzzleworks"), tier-3 upgrade message, end session, sign out. Pass.
- AC-5: not run (I was told not to stop containers). By reading the code: with Catalog down the
  `game_id` lookups return empty, so the "seeded games" check and the browse checks FAIL and the
  script exits 1 (lines 246-250, 265-266). Looks right; still needs the run's own evidence.
- AC-6: not run (I was told not to run `verify.sh`). `scripts/verify.sh` is unchanged and already
  calls `scripts/flow-check.sh` (lines 49-55 at `8556170`).
- AC-7: `git diff 8556170 HEAD -- DECISION_LOG.md` is empty; 10 `D-7x` rows; D-65 to D-69 present.
- AC-8: the Fallback section in `docs/STATUS.md` has both commands; `scripts/demo-reset.sh` exists
  at the tag.
- AC-9: P-05 is in `PROMPT_JOURNAL.md` (line 91, committed in `8556170`, before this run).
- AC-10: the diff touches only `docs/STATUS.md`, `scripts/flow-check.sh` and `work/`; no `src/`,
  test, `compose.yaml`, `pom.xml` or `.github/` change.
- Secrets: failure and success lines print only the expected text, never the response or the
  headers, so the `gf_token` cookie is never echoed; the cookie jar is a `mktemp` file removed on
  exit (line 31). The fixed password is for a throwaway test account, not a secret.

No blockers.

## Findings

1. **should-fix**: `scripts/flow-check.sh` lines 98, 168, 230. Three checks cannot fail in any
   useful way. They inflate the count that AC-4 measures (at least 34), and since later runs
   "never remove a check", they will stay weak for good.
   - Line 230: `expect_status "sign out" ... "302" "/"`. Any redirect URL contains `/`, so this
     passes for any 302, even a redirect to `/login?expired` or to an error page. Compare with the
     whole URL (`"$BASE/"`) or anchor the end.
   - Line 168: `expect_text "account region" "$html" "EU"`. "EUR" from line 167's
     "Premium (MONTHLY, EUR)" already contains "EU", so this check passes whenever line 167 passes.
     Match the label the account page puts next to the region instead.
   - Line 98: `expect_text "game count" "$html" " games"`. Any text with the word " games" matches.
     Match the number pattern (for example `grep -E '[0-9]+ games'`) or the exact count from the seed.
   The run still has more than 34 meaningful checks without these three, so AC-4 holds, but the
   safety net is weaker than its total suggests.

2. **nit**: `scripts/flow-check.sh` lines 246-250. The "seeded games found" check runs at top
   level, not in a function. The idea's constraint says "Each check is a small function with a
   comment" (and AC-4 repeats it). A `check_seeded_games` function would be consistent. Several
   functions also hold many checks (`check_subscribe` has 9 PASS/FAIL lines, `check_play` has 7).
   One function per step of the flow is a fair reading, but say so in a comment.

3. **nit**: `scripts/flow-check.sh` lines 155, 157, 159. `planId=2` is hard-coded for Premium,
   but game ids are looked up by title on purpose ("ids are not hard-coded", line 83). Run
   02-flyway moves the seed data into migrations, and if plan ids change there this check fails
   for the wrong reason. Either look the id up on `/plans` or add a comment saying why 2 is fixed.

4. **nit**: `scripts/flow-check.sh` line 142. "sign in redirects" greps the status line for
   `302` anywhere in it. That works, but unlike the other redirect checks it does not confirm
   where the redirect goes. Use `status_of` with `expect_status` like the other redirects.

5. **nit**: `docs/STATUS.md`, Fallback section (about lines 12-19). It does not warn that
   `scripts/demo-reset.sh` runs `docker compose down -v` and deletes every account, subscription
   and session in the local stack. It also does not say that `git checkout v1.0-demo` needs a
   clean working tree and leaves a detached HEAD. Debra would use this under pressure the day
   before the demo, so one warning sentence would help.

6. **nit**: records. `docs/conventions.md` ("Records, update in the same commit") asks for
   `CHANGELOG.md` and `docs/VERIFICATION.md` entries for significant generated components. The
   commit adds `scripts/flow-check.sh` without either. The spec does not ask for them, so this is
   about the house rules only. If the run's closing step already plans these entries, ignore this.

## Resolution (by the builder, after the review)
1. Fixed: "sign out" now compares the exact status and URL; "account region" looks for
   "Region EU"; "game count" matches `[0-9]+ games`.
2. Fixed: the seed lookup is its own function, `check_seed_lookup`.
3. Fixed: the Premium plan id is looked up on the plans page (`plan_id "Premium"`).
4. Fixed: "sign in redirects home" checks the `Location` header is the home page.
5. Fixed: the Fallback section warns that `demo-reset.sh` deletes all local data and that the
   checkout needs a clean tree and leaves a detached HEAD.
6. Fixed: `CHANGELOG.md` and `docs/VERIFICATION.md` entries added.
Full `scripts/verify.sh` and `acceptance.sh` rerun after the fixes: both pass.
