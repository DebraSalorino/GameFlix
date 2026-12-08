# Spec: 28-release-documents

SPEC-R2 12 (records), 10 (demo tools), 11 R10 gate. Every criterion traces to `idea.md`. Runs 01 to
27 are all done (`work/backlog.md`); none is blocked or queued, so every feature they built is
documented and nothing is listed as "not built" because of a run.

## Documents and what each must hold

| File | Must hold |
|---|---|
| `README.md` | Components table for release 2 (profiles, lifecycle, administration, audit, export, deletion); clone-to-running steps (`scripts/make-env.sh`, `scripts/build-jars.sh`, `docker compose up --build -d --wait`); every variable of `.env.example` in its table; scripts `verify.sh`, `flow-check.sh`, `demo-time-travel.sh` (`renew-due`, `grace-over`, `deletion-due`, stated as a demo tool), `demo-reset.sh`, `a11y-gate.sh`, and `java tools/LoadCheck.java`; administrator sign-in (`admin@gameflix.test`, `ADMIN_PASSWORD`, pages under `/admin`); the fallback `git checkout v1.0-demo` then `scripts/demo-reset.sh`; test commands and counts from the final verify; links to `docs/api/`, `docs/PERFORMANCE.md`, `docs/RUNBOOK.md`. |
| `docs/KNOWN_LIMITATIONS.md` | Built features removed from "Deferred" (profiles, tier schedules); email, password reset, Stripe and HTTPS kept with their SRS numbers; the limits the runs recorded; a sentence that no run is blocked or unbuilt. |
| `docs/TECH_DEBT.md` | TD-01 closed (run 02); TD-05 and TD-08 updated; the SPEC-R2 12 shortcuts present: in-memory rate limiter and cache, code-level append-only audit, contract test depth (TD-26), unscanned signed-in pages (TD-27), no CSRF tokens on administrator forms. |
| `docs/adr/` | ADR-004 "Superseded by ADR-005"; ADR-005 to ADR-008 exist (already true; checked). |
| `docs/walkthroughs/` | At least one walkthrough per done run 02 to 27 (01 is the safety net: the flow check is its record), in the existing format; an index `docs/walkthroughs/README.md` mapping each run to its file. |
| `docs/VERIFICATION.md`, `docs/TEST_REPORT.md` | VERIFICATION: a row per release 2 component (runs 02 to 27). TEST_REPORT: date, commit, per-module test counts from the final `scripts/verify.sh` surefire reports, flow-check total. |
| `docs/AI_DISCLOSURE.md` | Release 2: the unattended backlog runs (prompts P-05 to P-09), subagents for acceptance tests and reviews, what was checked how, the limits (no browser used by the runs except the axe scan's headless Chrome; CI not readable). |
| module READMEs | Each describes release 2 endpoints/features of its module and how to run its tests; `auth-service/README.md` changes only above the kept graded README (D-61). |
| `docs/RUNBOOK.md` | Start, stop, logs, fresh data, roll back to a tag (`v1.0-demo`), rotate the signing key (kept), the jobs switch. |
| `CHANGELOG.md` | A `## 2.0.0` heading (dated 2026-12-07) holding the release 2 lines, one per user-visible change. |
| `docs/SPEC.md` | Unchanged except one line at the top pointing to `docs/SPEC-R2.md`. |
| `.env.example` | Every variable that `compose.yaml` reads (`${VAR}`) appears with a comment line above it. |
| `docs/STATUS.md` | Rewritten in its existing shape: every run 01 to 28 named done (or blocked) matching `work/backlog.md`; failed or not done; "For Debra to check" (CI runs incl. the accessibility job, a browser walk-through of each new page); questions. |

## Acceptance criteria
- **AC-1** `CHANGELOG.md` has a `## 2.0.0` heading.
- **AC-2** `docs/SPEC.md` differs from main only by lines added at the top, and one of them names `docs/SPEC-R2.md`.
- **AC-3** Every `${VAR}` in `compose.yaml` is a `VAR=` line in `.env.example` with a `#` comment line directly above it (or above its group).
- **AC-4** `docs/STATUS.md` names each run slug 01 to 28 with the same status word as `work/backlog.md`.
- **AC-5** `docs/walkthroughs/README.md` maps each done run 02 to 27 to an existing walkthrough file.
- **AC-6** No feature listed as "not built" in KNOWN_LIMITATIONS belongs to a run marked done (checked by the absence of rows for profiles and tier schedules in "Deferred features", and the presence of email, password reset, Stripe, HTTPS rows with their SRS numbers).
- **AC-7** ADR-004 says "Superseded by ADR-005"; ADR-005..008 exist; TD-01 is marked closed; TECH_DEBT mentions CSRF on administrator forms, the in-memory rate limiter, the audit log's code-level append-only rule.
- **AC-8** README mentions `verify.sh`, `flow-check.sh`, `demo-time-travel.sh`, `deletion-due`, `v1.0-demo`, `admin@gameflix.test`, `LoadCheck`, and every variable name in `.env.example`.
- **AC-9** A fresh clone into a temporary folder reaches a healthy stack using only the README's commands, and `scripts/flow-check.sh` passes on it (evidence `docs/evidence/run-28-fresh-clone.txt`).
- **AC-10** `scripts/verify.sh` passes (full).
