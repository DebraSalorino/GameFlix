# Assumptions: 36-account-and-plans

- **A-1 (Sessions heading; D-127):** the account panel's heading is "Sessions" (the idea's panel name);
  its first line, "Active sessions on this account, with the profile and device of each.", keeps
  the words `SessionsPagesWebTest` reads before the table.
- **A-2 (includes line):** built from the plans list (`includesLines`): a plan includes its own
  tier and every lower one, so the line follows the plan names Subscription sends.
- **A-3 (play cover):** one more Catalog call on the playing page; if it fails or answers nothing
  the page has no picture and the session runs. The picture is decorative (`alt=""`): the h1
  names the game.
- **A-4 (history cards):** history entries have no genre, tier or leaving date, so `PlayedGame`
  answers an empty genre list, false and 0 for the shared card.
- **A-5 (STATUS heading):** "For Debra to check" became "For Debra to check in a browser (and
  before the demo)", as the idea's Done-when 6 names it; its other items stay.
- **A-6 (pay page):** has no order summary: the page only knows the subscription id.
- **A-7 (narrow width; D-127):** forms and confirmations use 640px (`gf-narrow`), not DESIGN.md's
  440px, because the checkout and account-delete pages hold long sentences and summaries.
