# Result: 21-admin-accounts

**Done.** Administrators find accounts by username or email, change a region (applies to the next
token), unlock an account, cancel an active subscription (with a confirmation box), and grant a
user an entitlement override for one game until a chosen UTC moment. Every change is audited in the
same transaction; `PUT .../subscription` answers 405 (no payment edits). The account page combines
Auth's and Subscription's answers and still shows Auth's data when Subscription is down. (D-102)

- Acceptance: 31/31. Full verify: PASS, 130 flow checks (a user without a plan is refused, gets an
  override from the administrator, and plays the tier-3 game; the expiry round-trips in UTC).
- Review: no blockers, 3 should-fix, 9 nits; all fixed. The API's lack of a user/game existence
  check (rule E-1) is recorded in KNOWN_LIMITATIONS; the page checks the account first.
- Evidence: `docs/evidence/run-21-admin-accounts.txt`.
