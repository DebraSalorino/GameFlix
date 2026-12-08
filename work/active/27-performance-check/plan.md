# Plan: 27-performance-check

1. Acceptance checks (subagent): `acceptance.sh` for AC-1 to AC-3 and AC-5 (and AC-4 against the
   evidence file). Confirm they fail (no tool). Commit.
2. `tools/LoadCheck.java` (drafted, then reviewed against the spec). AC-1 to AC-3 pass.
3. Run it against the stack (fresh `scripts/verify.sh` stack); save `docs/evidence/load-check.txt`.
4. `docs/PERFORMANCE.md` from that output; KNOWN_LIMITATIONS row, TECH_DEBT TD-05/TD-08 notes,
   walkthrough, VERIFICATION, CHANGELOG, README pointer.
5. Full verify, review, fixes, result, merge.
