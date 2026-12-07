# Performance check

## Goal
Measure the stack against the SRS performance thresholds and report the result (REQ-PRF-001
to 006). SPEC-R2 section 9.3.

## Who it is for
Debra, for the "known limitations" part of the video and the maintenance plan.

## Behavior
- `tools/LoadCheck.java`: one plain Java 21 file with no dependencies, run with
  `java tools/LoadCheck.java`. It registers and subscribes a set of test users, then drives
  100 concurrent users for 30 seconds each against: catalog search
  (`GET /api/v1/games?q=ember`), the plans list, the home page, and play requests.
- It prints, per target, the request count, error count and the 95th and 99th percentile
  times beside the threshold: entitlement checks p95 < 100 ms and p99 < 250 ms; catalog search
  p95 < 300 ms; ordinary API requests p95 < 500 ms; pages p95 < 1200 ms. Each line ends PASS
  or MISS.
- Failure case: when the stack is not running it prints "GameFlix is not reachable at
  http://localhost:8081" and exits 1 without a stack trace.
- `docs/PERFORMANCE.md` reports the numbers from one run on this Mac, what missed and the
  likely reason (for example search in Java, TD-05).

## Out of scope
Enforcing thresholds in CI. Tuning the services to meet them. Adding a load-testing tool.

## Constraints
Uses `java.net.http.HttpClient` and virtual threads. Base URLs from arguments with the local
defaults. It needs the registration rate limit raised (`RATE_LIMIT_REGISTER_PER_IP`), which
the file's header comment explains. Commented for a learner like the rest of the code.

## Depends on
19-cache-and-overrides.

## Done when
1. `scripts/verify.sh` passes.
2. `java tools/LoadCheck.java` against the running stack exits 0 and its output is saved in
   `docs/evidence/load-check.txt`.
3. With the stack stopped it exits 1 with the plain message.
4. `docs/PERFORMANCE.md` has one row per threshold with the measured value and PASS or MISS.
5. The percentile method has a small self-test that runs at start-up: the 95th percentile of
   1 to 100 is 95.
