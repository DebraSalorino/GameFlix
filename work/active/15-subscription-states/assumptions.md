# Assumptions: 15-subscription-states

1. **"With `period_end` ahead" applies to CANCELED only** (SPEC-R2 7.2): ACTIVE, GRACE and PAST_DUE
   are current whatever the date, because run 16's job moves them on; `hasAccess` still says
   false for an ACTIVE subscription whose period has ended. Until run 16, such a subscription
   blocks a new checkout. (D-94)
2. **"Newest" means the highest id** among the current statuses.
3. **Cancel needs ACTIVE**; no current subscription, GRACE, PAST_DUE or CANCELED → 409 with the same
   message. Canceling is not audited (SPEC-R2 3.2 does not list it).
4. **One price per plan**: the invoice amount is the plan's monthly or annual price, labelled in the
   subscription's currency (as the plans page already shows prices).
5. **`hasAccess` comes from `EntitlementService.grantsAccess`** (one rule, E-3); the grace length
   (7 days) is one constant there.
6. **The old repository method** `findFirstByUserIdAndStatusOrderByPeriodEndDesc` was removed: no
   code uses it any more.
7. **Test step**: the acceptance-test subagent was stopped by Debra (P-07) after writing every file;
   the files were checked (they compiled except for the contract's symbols, acceptance 5 of 12)
   and committed before the code (6b1c88b). The existing 409 checkout test changed its expected
   text on purpose, as the idea requires.
