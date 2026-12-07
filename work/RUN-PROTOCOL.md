# Run protocol

This run is unattended. Do not stop to ask for approval. Work through
the stages in order inside work/active/<slug>/.

1. Read CLAUDE.md, docs/architecture.md, docs/conventions.md, idea.md,
   and the SPEC-R2.md sections idea.md names. Read docs/STATUS.md.
2. From an up-to-date main, create branch run/<slug>.
3. Write spec.md: numbered acceptance criteria, each testable, each
   traceable to idea.md.
4. Write acceptance tests from spec.md before any implementation. Use a
   subagent or fresh session for this if one is available. Confirm the
   tests fail because the feature is missing.
5. Write plan.md: ordered steps and the files each step touches.
6. Implement one step at a time. Run `scripts/verify.sh quick` after
   each step and commit when it passes.
7. Run the full `scripts/verify.sh`. Then get an independent review: a
   subagent or fresh session with no memory of the build compares the
   full diff against spec.md and writes review.md. Fix every finding,
   then rerun the full scripts/verify.sh.
8. Write result.md: what was built, the final verify output, known gaps.
   Update the records docs/conventions.md lists (walkthrough,
   VERIFICATION, TECH_DEBT, KNOWN_LIMITATIONS, CHANGELOG, module
   schema.sql, .env.example) and docs/STATUS.md. Move the folder to
   work/done/ and set the run to done in work/backlog.md. Commit.
9. Merge: fast-forward main to run/<slug> and push main and the branch.
   If main has moved, rebase the branch, rerun the full verify, then
   merge. (The `gh` command is not installed, so no pull request.)

Rules
- When something is ambiguous, choose the most reasonable reading,
  record it in assumptions.md with the reason, add a row to
  DECISION_LOG.md as "Proposed by Claude Code, Pending review", and
  continue.
- Do not edit scripts/verify.sh, and do not delete, skip or weaken
  existing tests or checks in scripts/flow-check.sh. Adding checks to
  flow-check.sh is expected. Change an acceptance test only if it
  contradicts spec.md, and log that change in assumptions.md.
- Stay inside this repo and this branch. No deploys, no production
  credentials, no destructive commands outside the repo. Never move the
  tag v1.0-demo.
- Build only what idea.md asks for. Put other ideas in result.md.
- If scripts/verify.sh fails five times on the same step, stop the run.
  Write result.md describing the blocker and what was tried, mark the
  run blocked in work/backlog.md, push the branch without merging, and
  return to main.
- Never report the run as done while scripts/verify.sh is failing.
- main must never hold a failing test. Only step 9 changes main.

Running the whole backlog
When asked to run the backlog, take the first run in work/backlog.md
whose status is queued and whose dependencies are all done, set it to
active, and follow the stages above. When it ends, done or blocked,
take the next one. A run whose dependency is blocked stays queued and
is skipped. Stop when no run can start, and finish by rewriting
docs/STATUS.md: runs done, runs blocked and why, what Debra must check
in a browser, and questions for her.

If the release 1 demo is ever needed again: `git checkout v1.0-demo`,
then `scripts/demo-reset.sh`.
