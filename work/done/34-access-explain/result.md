# Result: 34-access-explain

**Status:** done, 2026-12-08. D-124 (Claude Code, pending review).

**Built:** `GET /api/v1/access-check?gameId=` (`AccessCheckController`,
`EntitlementService.explain`): all five conditions with a detail line each, `allowed` and
`reasonCode` as a play request would answer, read-only; the same condition methods as playing
(`countActiveSessions` shared); `region_currency.display_name` (V9) for readable region names;
override expiry query; OpenAPI `checkAccess`; flow check `check_access_check`.

**Verify:** full `scripts/verify.sh` PASS (163 flow checks, three new); subscription tests 271;
`acceptance.sh` 11 of 11.

**Review:** approved, no blocker; 2 should-fix (both fixed: agreement tests for risky cases,
clearer SUBSCRIPTION wording), 6 nits (`review.md`).

**Known gaps:** region names exist only in Subscription; Auth's region list still shows codes.

**Other ideas (not built):** the web page that shows it (run 35).
