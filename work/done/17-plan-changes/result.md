# Result: 17-plan-changes

**Status:** done · SPEC-R2 7.5, 8.2; REQ-SUB-034 to 039; D-97

## What was built
- Subscription: V5 `pending_plan_change`; prorated upgrade quote and immediate upgrade (UPGRADE
  invoice; 2.42 in the worked example); downgrade scheduled for renewal, replaced or undone;
  applied at renewal before charging (row removed only after the save); removed by cancel/upgrade.
- Web: plans page ("Current plan", "Upgrade to …", "Switch at renewal", "Keep my current plan"),
  upgrade page with simulated Pay/Decline, account-page line and notice.
- Flow checks: 105.

## Final verify output
```
== 1/4 MySQL for the auth integration tests ==
== 2/4 Tests: compile, unit tests, integration tests, package ==
== 3/4 Build the JARs and start the whole stack ==
== 4/4 End-to-end flow check ==
TOTAL: 105 passed, 0 failed
VERIFY FULL: PASS
```
Acceptance: `TOTAL: 11 passed, 0 failed, 0 skipped`.

## Known gaps
- No interval switch or refunds; quote vs charge can differ by a cent (KNOWN_LIMITATIONS).
