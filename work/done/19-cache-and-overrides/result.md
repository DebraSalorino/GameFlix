# Result: 19-cache-and-overrides

**Status:** done · SPEC-R2 7.7, 7.8; REQ-ENT-025 to 027; REQ-ADM-021; D-99

## What was built
- Subscription: access rules cached per game for 60 s (`gameflix.entitlement.cache-seconds`; 0 =
  off; never stale, 404 never cached); V7 `entitlement_override`; an unexpired override lets one
  user play one game without conditions 1 and 2 (license, region and the session limit still apply;
  limit 1 without a plan).
- Flow check: stops this project's catalog-service, proves it is down, plays from the cache, starts
  it again (restart guaranteed by an exit trap). 112 checks.

## Final verify output
```
== 1/4 MySQL for the auth integration tests ==
== 2/4 Tests: compile, unit tests, integration tests, package ==
== 3/4 Build the JARs and start the whole stack ==
== 4/4 End-to-end flow check ==
TOTAL: 112 passed, 0 failed
VERIFY FULL: PASS
```
Acceptance: `TOTAL: 15 passed, 0 failed, 0 skipped`.

## Known gaps
- Changes (tier, license, unpublishing) can take up to 60 s; overrides are created in run 21.
