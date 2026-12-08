# Assumptions: 28-release-documents

1. **No run is blocked or queued**, so every feature of runs 01 to 27 is documented as built and no
   "not built" row comes from a run.
2. **The fresh clone was cloned from this repository's branch** (`run/28-release-documents`), not
   from GitHub, because the README changes reach GitHub only at the merge; the files are the same.
   The scratch stack used Compose project `gameflix` and was removed with `down -v` afterwards; this
   project's stack was stopped with `docker compose down` (data kept) for the ports and restarted.
3. **The walkthrough index** (`docs/walkthroughs/README.md`) was written while the acceptance checks
   were being written; the checks were committed first and AC-5 was already met.
4. **TEST_REPORT counts** come from the surefire reports of `scripts/verify.sh quick` on `b1d2dc9`
   (the last code commit); run 28 changes no code.
5. **CHANGELOG:** the "Unreleased (release 2 work)" section became `## 2.0.0 (2026-12-07)` and the
   release 1 date heading became `## 1.0.0 (2026-12-02, tag v1.0-demo)`.
6. **Found, not changed (documents only):** `GAMEFLIX_JOBS_ENABLED` is not passed by `compose.yaml`
   although two `application.properties` comments say it works in Compose; recorded in STATUS as a
   question and in the RUNBOOK as it really is.
7. **Docs by a subagent:** README, RUNBOOK and the module READMEs were drafted by a subagent and
   checked by the acceptance checks and the independent review.
