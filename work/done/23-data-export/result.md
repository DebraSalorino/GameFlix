# Result: 23-data-export

**Done.** "Download my data" on the account page asks Auth to collect the account (never the password
hash), profiles and consent, plus Catalog's favorites and play history and Subscription's
subscriptions, invoices and sessions (each with the user's own token) into one JSON document. The
link works once, expires after 7 days, and only the token's SHA-256 is stored. Download needs no
sign-in; a used, expired or unknown link is 410; a service outage while collecting is 503 with
nothing stored. (D-104)

- Acceptance: 38/38. Full verify: PASS, 138 flow checks (link shown once with "This link works
  once.", first download has this user's account, second download 410).
- Review: no blockers, 3 should-fix (no-store headers, export and audit in one transaction,
  exports never purged), 7 nits; fixed or recorded (KNOWN_LIMITATIONS, TD-25).
- Evidence: `docs/evidence/run-23-data-export.txt`.
