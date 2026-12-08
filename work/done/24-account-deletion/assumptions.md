# Assumptions: 24-account-deletion

1. **Service name:** the idea's `AccountService.anonymizeDue` is `AccountDeletionService.anonymizeDue`
   (one class for request, recovery and anonymization; the name says what it does).
2. **The subscription check reuses run 23's export** (`GET /api/v1/me/export` lists every
   subscription with its status), so no new endpoint; PENDING counts as blocking, as the idea says.
3. **Wrong username** → 400 "The username does not match" (the idea gives no wording).
4. **The recovery code:** 20 characters from an alphabet without look-alikes (no I, L, O, 0, 1), in
   four groups of five; case, spaces and hyphens are ignored when it is typed back; only its SHA-256
   is stored and it is compared in constant time.
5. **One answer for every failed recovery** (unknown user, not pending, too late, wrong code).
6. **Sign-in refusal comes after the one bcrypt check** and is not counted as a failed attempt.
7. **Anonymization runs one transaction per account** (`TransactionTemplate`), after both internal
   deletes succeeded; a failing account is skipped and tried next run, the others continue.
8. **The anonymized row keeps its id, role, region and creation date** (invoices and audit rows
   point at it); username `deleted-{id}`, email null, an unusable password hash.
9. **The admin account page shows PENDING_DELETION / ANONYMIZED** from the stored status.
10. **The Auth job's interval is the shared `gameflix.jobs.interval-seconds` (60).**
11. **Tests written first and seen failing** (compile errors only on contract symbols; acceptance 5
    of 35 before the code).
12. **After the review:** PENDING no longer blocks deletion (D-106; the test-first parameterized test
    lost its PENDING case, which moved to `requestDeletion_unpaidCheckout_isAllowed`); a second
    request while pending is 409; anonymization skips an account with a renewing plan and isolates
    each account's errors; internal endpoints bind the path to the token's subject; "deleted-" is a
    reserved username prefix (D-107). The reviewer's probe account 104 (anonymized, with an ACTIVE
    subscription made before this fix) remains in the local demo volume; `scripts/demo-reset.sh`
    removes it.
