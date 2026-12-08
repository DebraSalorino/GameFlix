# Release 2 documents

## Goal
Bring every document in line with what release 2 actually built, so a fresh clone runs by the
README alone and Debra can find and explain each feature. SPEC-R2 section 12.

## Who it is for
Debra, her grader, and any later session.

## Behavior
Read `work/backlog.md` first and document only runs whose status is done. Runs that are
blocked or still queued are listed as not built.
- `README.md`: new variables, new scripts (`verify.sh`, `flow-check.sh`,
  `demo-time-travel.sh`), how to sign in as the administrator, the demo tools, and the
  fallback to `v1.0-demo`.
- `docs/KNOWN_LIMITATIONS.md`: remove what is now built. Keep email, password reset, Stripe
  and HTTPS with their SRS numbers, plus the limits the runs recorded and any run not built.
- `docs/TECH_DEBT.md`: TD-01 closed; TD-05 and TD-08 updated; the new shortcuts listed.
- ADRs: ADR-004 "Superseded by ADR-005"; ADR-005 to ADR-008 exist for the runs that were done.
- One walkthrough per feature in `docs/walkthroughs/`, in the existing format.
- `docs/VERIFICATION.md`, `docs/TEST_REPORT.md` (test counts per module from the final
  verify), `docs/AI_DISCLOSURE.md`, each module's README, `docs/RUNBOOK.md` (start, stop,
  roll back to a tag, rotate the signing key).
- `CHANGELOG.md`: a `2.0.0` section, one line per user-visible change.
- `docs/SPEC.md`: unchanged except one line at the top pointing to `docs/SPEC-R2.md`.
- `docs/STATUS.md`: rewritten in its existing shape: done, failed, "For Debra to check" (CI
  runs, a browser walk-through of each new page), questions.
- Failure case to avoid: a document that describes a feature whose run is blocked.

## Out of scope
Any application code. Rewriting `docs/SPEC.md` or `docs/SPEC-R2.md`. Debra's own
"Human-written:" sections, which must not be changed by AI (D-61).

## Constraints
Every statement must be checkable against the code or a file in `docs/evidence/`. Leave "What
Debra changed and why:" lines in `PROMPT_JOURNAL.md` for her.

## Depends on
Every earlier run being done or blocked.

## Done when
1. `scripts/verify.sh` passes.
2. A fresh clone into a temporary folder reaches a healthy stack using only the README's
   commands, and `scripts/flow-check.sh` passes on it (evidence saved).
3. Every feature named in `docs/KNOWN_LIMITATIONS.md` as "not built" has no run marked done,
   and every done run has a walkthrough file.
4. `CHANGELOG.md` has a `2.0.0` heading.
5. Every variable in `compose.yaml` appears in `.env.example` with a comment.
6. `docs/STATUS.md` names each run as done or blocked, matching `work/backlog.md`.
