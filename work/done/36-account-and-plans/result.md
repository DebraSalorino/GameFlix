# Result: 36-account-and-plans

**Status:** done, 2026-12-08. D-127 (Claude Code, pending review).

**Built:** the subscriber pages in the design, with every form, field, address and message kept:
`/plans` (three panels, "Current plan" badge and accent border, "N people at once", "Includes
Essential and Premium games"); checkout, upgrade, pay, payment and cancel confirmation (a narrow
panel with an order summary); `/account` (notices, then five panels: Plan, Billing history,
Sessions, Security, Privacy; tables scroll in their own box); `/profiles` (96px tiles) and
`/account/profiles` (panels); `/favorites` and `/history` (cover cards, the new `cover-card-gone`
fragment, empty states with "Browse games"); the playing page (cover, start time; heartbeat ids
kept). No `style=` left in these twelve templates.

**Verify:** full `scripts/verify.sh` PASS (165 flow checks, unchanged); web tests pass
(`SubscriberPagesDesignTest` 10, `PlayPageDesignTest` 2, `SubscriberTemplateFilesTest`);
`acceptance.sh` 22 of 22; axe gate PASS on `/plans` and `/login`; screenshots.

**Review:** no blocker, 5 should-fix (all fixed), 10 nits (`review.md`).

**Known gaps:** signed-in pages are not in the axe scan (they need a session); the playing page
makes one more Catalog call for its cover.

**Other ideas (not built):** a mockup for the account page at phone width.
