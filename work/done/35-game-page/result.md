# Result: 35-game-page

**Status:** done, 2026-12-08. D-125, D-126 (Claude Code, pending review).

**Built:** the game page after the mockup: breadcrumb, cover (or wide art across the top),
badges, title, meta line, the action panel with the five existing states and their wording plus
"Playing as {profile}. N of M sessions in use.", leaving and tier-change notices, "About this
game" with a details list, the "Your access" checklist from run 34's explanation (icons with
"Passed"/"Not met" for screen readers; "Access details are unavailable right now." on failure),
"More like this" (6 cover cards). Catalog's detail gains `leavingOn`; web `AccessCheck`,
`AccessCheckCondition`, `AccessRow`, `SubscriptionClient.accessCheck`.

**Verify:** full `scripts/verify.sh` PASS (165 flow checks, two new); web tests 344;
`acceptance.sh` 16 of 16; axe gate PASS on `/games/1` and `/games/5`; screenshots.

**Review:** no blocker, 4 should-fix (all fixed), 11 nits (`review.md`).

**Known gaps:** the page makes 5 or 6 service calls (game, plans, current subscription, access
check, similar games, favorites), more than the idea's four (D-125); region codes, not names, in
"Available in".

**Other ideas (not built):** cache plans and genres in the web frontend; notice icons (run 37).
