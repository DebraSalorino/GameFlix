# Assumptions: 35-game-page

- **A-1 (wording; D-126):** the mockup's longer lines ("… sessions in use on this account.", "… Your play
  history keeps it after that.") are shortened to the idea's exact text.
- **A-2 (service calls; D-125):** the idea allows at most four calls. The page calls the game, the plans,
  the current subscription, the access check, the similar-games search and, with a profile,
  the favorites (plus the top bar's own calls). The new ones are the access check and the
  search; both are extras that fail quietly.
- **A-3 (regions):** "Available in" shows the codes (US, EU, UK): region names live in
  Subscription (D-124), and the game page reads the game from Catalog.
- **A-4 (screenshot):** `scripts/screenshots.sh` saves `/games/1` (signed out); the signed-in
  checklist is covered by tests, the flow check and Debra's browser check.
- **A-5 (comments):** Thymeleaf sends HTML comments to the browser, so comments near the checked
  headings avoid their exact words.
- **A-6 (favorite button; D-126):** moved into the action panel, below the action, for every viewer state
  with a selected profile (as before, only its place changed).
