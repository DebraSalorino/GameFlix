# Result: 24-account-deletion

**Done.** A user deletes the account with the password and the username typed again (a running,
grace or unpaid-renewal plan must be canceled first); sessions end, every sign-in is revoked, and a
recovery code is shown once (hash stored). Sign-in and refresh are refused until the code restores
the account within 14 days. Afterwards `AccountDeletionJob` anonymizes it, only after Catalog and
Subscription deleted their rows through SERVICE-token internal endpoints (ADR-008); invoices,
subscriptions and audit rows stay. (D-105, D-106, D-107)

- Acceptance: 43/43. Full verify: PASS, 143 flow checks (delete, sign-in refused, recover, sign in).
- Live: a throwaway account anonymized end to end (`demo-time-travel.sh deletion-due`).
- Review: 2 blockers (a plan bought with the old token survived anonymization; a registered
  `deleted-{id}` username blocked the job forever), 3 should-fix, 4 nits; all fixed or recorded,
  both blockers re-checked (unit tests, and blocker 1 live).
- Evidence: `docs/evidence/run-24-account-deletion.txt`.
