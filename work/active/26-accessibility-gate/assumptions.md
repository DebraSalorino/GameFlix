# Assumptions: 26-accessibility-gate

1. **No new action.** Node, Chrome and a matching chromedriver (`$CHROMEWEBDRIVER`) are part of
   GitHub's `ubuntu-latest` image, so the job uses `npx @axe-core/cli@4.14.1` (the scanner version
   is the pin) and skips the scanner's own chromedriver download, whose fixed major version would
   not match the runner's Chrome. Only the three already-pinned actions are used.
2. **"Needs review" results do not fail the gate**; only `violations` count (idea: "any violation
   with impact critical or serious"). The local scan has seven, all colour contrast on `<select>`
   elements over Bootstrap's arrow image, listed in the evidence for a human look.
3. **The login fix** (`#login-error` always rendered) came from a "needs review" item, not a
   violation: the scan reported no violation to fix, and this one was a real fault.
4. **The gate fails closed** on a missing, invalid or empty result file (a scan that saved nothing
   must not pass).
5. **The game page scanned is `/games/1`** (a seeded, published game).
6. **The local scan** used Node 24, Chrome 158 and chromedriver 158 installed in the session
   scratchpad (not in the repo).
7. **Acceptance checks added after the review** (four malformed-result cases for the gate); none changed or removed.
