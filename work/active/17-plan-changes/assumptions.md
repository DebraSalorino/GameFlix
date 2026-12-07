# Assumptions: 17-plan-changes

1. **409 message** for plan changes on a non-ACTIVE (or missing) subscription: "Only an active
   subscription can change plan" (the spec gives only the status). (D-97)
2. **A DECLINED upgrade is invoiced** (UPGRADE, FAILED) for the prorated amount, as SPEC-R2 7.5 says.
3. **A pending change is applied at renewal whatever the payment outcome**: the switch happens at
   the period end, then the renewal (PAID or FAILED → grace) is charged at the new plan's price.
4. **`upgrade` returns `Object`** (the current subscription or the declined body), because the
   endpoint answers 200 with either shape (SPEC-R2 7.5); the web reads only `status`/`message`.
5. **Prorating uses whole seconds** and rounds half-up to 2 decimals; after the period end the
   amount is 0.00.
6. **The plans page** shows plan-change actions instead of checkout whenever the user has a current
   subscription (any status); the actions themselves are refused (409 → notice) unless ACTIVE.
7. **Tests written first and seen failing** (compile errors only on contract symbols; acceptance
   1 of 6 before the code; the test writer also compiled them against empty stubs and saw the new
   tests fail).
