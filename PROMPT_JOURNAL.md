# Prompt Journal: GameFlix final build

One entry per prompt Debra gives Claude Code. The prompt journal of the earlier
Auth Service work is kept in `auth-service/PROMPT_JOURNAL.md`.

## P-01 · 2026-12-02 · Kickoff (unattended run, D-25)

**Prompt:** "Read docs/KICKOFF_PROMPT.md and do what it says." The kickoff prompt
(`docs/KICKOFF_PROMPT.md`) says: read `CLAUDE.md` and `docs/SPEC.md` in full and follow the
"Unattended run" section; create `.env` without displaying it; use only this project's Compose
MySQL (host port 3307), including for the auth integration tests; copy
`../gameflix-auth-service` into `auth-service/` without `.git`, `.env` or
`application-local.properties`, never modify the original and never touch `../gameflix`; then
work through SPEC section 10, phases 0 to 6, committing and pushing after each, and finish by
writing `docs/STATUS.md`.

**What was produced:** phases 0 to 6 in eight commits on `main` (`fff48c7` to the final
documents commit): `auth-service` copied and extended (region, legacy endpoints, admin seed);
`catalog-service`, `subscription-service` and `web-frontend` built from SPEC sections 6 to 8;
`compose.yaml`, CI with SBOM and Trivy gate, scripts; README, four ADRs, test report, AI
disclosure, known limitations, technical debt, verification notes, one walkthrough per feature,
and gate evidence for every phase in `docs/evidence/`. 51 tests pass. Decisions D-27 to D-62 in
`DECISION_LOG.md`, all "Pending review". Results, open checks and questions: `docs/STATUS.md`.

**What Debra changed and why:**

## P-02 · 2026-12-02 · D-41 fix, SRS numbers, tier filter, decision statuses

**Prompt:** "Read docs/STATUS.md. Three changes, then update the records, commit and push.
1. Fix D-41: GET /api/v1/games/{gameId}/access-rules returns 404 {"message":"Game not found"}
for any game whose status is not PUBLISHED. A PUBLISHED game outside its license window still
returns its rules, so LICENSE_EXPIRED still works. Add a GameServiceTest for it, rerun the phase 3
curl check for the DRAFT game, and remove the limitation from docs/KNOWN_LIMITATIONS.md. Log it as
a decision by Debra on Claude's recommendation, replacing D-41's open question.
2. In docs/KNOWN_LIMITATIONS.md, replace each "—" in the SRS column: [25 features with their SRS
numbers, as now shown in that file]. Note in the file that Claude (chat) supplied these from the SRS.
3. Change D-35: the catalog `tier` filter shows every game available at that tier, meaning games
whose tier is less than or equal to the value (tier=2 shows tier 1 and tier 2 games). Update
GameService, its tests (add one showing tier=2 returns tier 1 and 2 games and excludes tier 3),
and the filter's label on the catalog page so it reads as "available at", for example "Available
at tier 2". Update the browse-catalog walkthrough. Log it as a decision by Debra that replaces D-35.
Also record in DECISION_LOG.md: D-54 stays as is (keep the Tomcat override), and D-37 accepted by
Debra. Add an entry to PROMPT_JOURNAL.md recording this prompt. Run all the tests before
committing. When you finish, update docs/STATUS.md."

**What was produced:** `GameService.getAccessRules` refuses non-PUBLISHED games (D-63);
`matchesFilters` keeps games with tier ≤ the filter, and the catalog page reads "Available at
tier N" (D-64); three new `GameServiceTest` tests (54 tests in total, all passing); SRS numbers in
`docs/KNOWN_LIMITATIONS.md` and the DRAFT-game limitation removed; walkthroughs, test report,
verification notes and changelog updated; D-35 replaced, D-37 and D-54 accepted, D-41's question
answered, in `DECISION_LOG.md`. The phase 3 curl check was rerun in Compose, plus the DRAFT game
(access rules 404, play 404, no session) and the tier filter: `docs/evidence/prompt-02.txt`.
SPEC.md section 6 still says access rules are returned "for any game that exists"; it was not
edited (D-63 records the change).

**What Debra changed and why:**

## P-03 · 2026-12-02 · SPEC.md wording for D-63 and D-64

**Prompt:** "In docs/SPEC.md section 6, make two wording changes so the spec matches the accepted
decisions, then commit and push: 1. The access-rules row: "Returns the rules for any PUBLISHED
game, whether or not it is inside its licensing window; a game that is not PUBLISHED is 404
(D-63)". 2. The GET /api/v1/games row: after "`tier` (1 to 3" add "; shows games whose tier is
that value or lower, D-64". Record this prompt in PROMPT_JOURNAL.md and clear the open question
in docs/STATUS.md."

**What was produced:** the two rows of `docs/SPEC.md` section 6 changed exactly as worded; the
SPEC.md question removed from `docs/STATUS.md` and listed under "Resolved". No code changed.

**What Debra changed and why:**

## P-04 · 2026-12-03 · Accept the pending decisions; ADRs to Accepted

**Prompt:** "In DECISION_LOG.md, change the status of every entry that says "Pending review" as
follows, keeping any note after it: D-05, D-20, D-36, D-40, D-49, D-58: "Accepted by Debra
2026-12-03, reviewed individually, on Claude's recommendation." Every other pending entry:
"Accepted by Debra 2026-12-03 (batch)". Leave D-24 as it is. Add a status note dated 2026-12-03
saying 41 entries were accepted as a batch on Claude (chat)'s sorting and six were reviewed
individually. Then set ADR-001, ADR-003 and ADR-004 to Accepted, update the "Pending review"
wording in docs/STATUS.md, record this prompt in PROMPT_JOURNAL.md, and commit and push. Change
no code."

**What was produced:** 47 statuses changed in `DECISION_LOG.md` (6 individual, 41 batch; notes
after "Pending review" kept; D-24 unchanged) and a status note dated 2026-12-03; ADR-001, 003 and
004 and the ADR index set to Accepted; `docs/STATUS.md` wording updated (and a stray blank line
that split its "Done" table removed). No code changed.

**What Debra changed and why:**


## P-05 · 2026-12-07 · One-pass build setup and the release 2 backlog

**Prompt:** "Unzip gameflix-one-pass-setup.zip into this folder, overwriting CLAUDE.md and
DECISION_LOG.md, then delete the zip. Commit the new files to main as "[AI-assisted] One-pass
build setup (D-79)" and push. Run scripts/verify.sh once before changing anything. If it fails
because of the script itself, stop and tell me; do not edit it. Then read work/RUN-PROTOCOL.md
and run the whole backlog in work/backlog.md from start to finish without stopping for approval.
Record this prompt in PROMPT_JOURNAL.md."

**What was produced:** The zip was not in this folder (it is in `~/Downloads`); an identical
unpacked copy was. Claude Code checked that the new `DECISION_LOG.md` kept all 64 earlier entries
unchanged (it adds D-65 to D-79). Its copy step was blocked by Claude Code's permission check
(overwriting `CLAUDE.md`); Debra ran the copy herself. The setup was committed as `1ee765c` and
pushed. The zip in `~/Downloads` was left for Debra to delete (outside this folder). Baseline
`scripts/verify.sh` (full): PASS. The backlog runs follow; their results are in
`work/done/*/result.md` and `docs/STATUS.md`.

**What Debra changed and why:**

## P-06 · 2026-12-07 · Keep going; raise the local login limits too

**Prompt:** "keep going. For run 08: raise the per-address and per-account login limits locally
the same way as the register limit (make-env.sh writes high values to .env). Keep the property
defaults and .env.example at the SRS values. Log it as a decision."

**What was produced:** Run 08 (rate limiting) follows this: `scripts/make-env.sh` writes
`RATE_LIMIT_LOGIN_PER_ACCOUNT=100`, `RATE_LIMIT_LOGIN_PER_IP=100` and `RATE_LIMIT_REGISTER_PER_IP=100`
for local use; the property defaults and `.env.example` stay at 15, 30 and 3 (SRS). Logged as D-87
(Debra). Results in `work/done/08-rate-limiting/result.md`.

**What Debra changed and why:**

## P-07 · 2026-12-07 · Pause after the current step

**Prompt:** "Finish the step you are on, commit it, then stop and wait for me. Do not start the next run."

**What was produced:** Nothing new; the acceptance-test subagent of run 15 was stopped before it
reported back, and no commit was made before P-08 arrived.

**What Debra changed and why:**

## P-08 · 2026-12-07 · Continue the backlog

**Prompt:** "Continue the backlog. Check git status and work/backlog.md first, finish the run that
was in progress, then carry on in order."

**What was produced:** Run 15 was active with its acceptance tests written but uncommitted (the
stopped subagent had finished the files: they compile except for the contract's missing symbols).
They were committed as the test step, then run 15 was finished and the backlog continued.

**What Debra changed and why:**

## P-09 · 2026-12-07 · Run the rest of the backlog (25 to 28)

**Prompt:** "Read CLAUDE.md, work/RUN-PROTOCOL.md and work/backlog.md. Runs 01 to 24 are
done. Run the rest of the backlog, 25 to 28, in order from start to finish
without stopping for approval and without stopping to report between runs.
Report once at the end. Record this prompt in PROMPT_JOURNAL.md."

**What was produced:** Runs 25-api-contract, 26-accessibility-gate, 27-performance-check and
28-release-documents, each on its own `run/<slug>` branch and fast-forwarded into main when its
full `scripts/verify.sh` passed. Results in `work/done/*/result.md` and `docs/STATUS.md`.

**What Debra changed and why:**

## P-10 · 2026-12-07 · Run 29: three follow-ups

**Prompt:** "Three follow-ups, as one new run named 29-follow-ups under the same
protocol (spec, tests first, review, full verify, merge). Add it to
work/backlog.md and log each item in DECISION_LOG.md as decided by Debra
on Claude (chat)'s recommendation.

1. Add the missing user_id indexes with a Flyway migration in each service
   that needs one. Then run scripts/demo-reset.sh, rerun tools/LoadCheck.java
   and add the new numbers to docs/PERFORMANCE.md beside the old ones.
2. Pass GAMEFLIX_JOBS_ENABLED through compose.yaml to the services that
   have jobs, default true, add it to .env.example, and correct the two
   settings-file comments.
3. Search: each query word may match by word start or by typo on its own.
   A game matches when every query word matches some title word; its score
   is the lowest level any word needed. "embr was" must find Ember Wastes
   Run. Update SPEC-R2.md section 6.4 to say so.

Do not stop to report until the run is merged."

**What was produced:** Run 29-follow-ups (D-111 to D-113): `work/done/29-follow-ups/result.md`.

**What Debra changed and why:**

## P-11 · 2026-12-08 · UX backlog: setup and runs 30 to 37

**Prompt:** "Set up the UX backlog from the files just extracted (docs/design/,
work/ux-backlog-rows.md, work/assets/):
1. Append the rows in work/ux-backlog-rows.md to work/backlog.md, and move
   each folder in work/assets/ux-runs/ to work/active/.
2. Append that file's decision rows to DECISION_LOG.md with the next free
   numbers.
3. Commit as "[AI-assisted] UX backlog setup" and push.
Then run 30 to 37 in order under work/RUN-PROTOCOL.md and
docs/design/DESIGN.md, without stopping for approval and without stopping
to report between runs. Report once at the end. Record this prompt in
PROMPT_JOURNAL.md."

(Before this prompt Debra unzipped `gameflix-ux-setup.zip` into the repository and created
`cover-originals/`.)

**What was produced:** backlog rows 30 to 37, D-114 to D-120, `cover-originals/` git-ignored
(D-118); runs 30 to 37 (`work/done/30-*` to `work/done/37-*`), all done and merged; decisions
D-121 to D-127 (Claude Code, pending review); 1,106 tests and 165 flow checks pass; open
questions in `docs/STATUS.md`.

**What Debra changed and why:**
