# Assumptions: 30-design-foundation

- **A-1:** DESIGN.md's profile chip shows the plan name too. The pages do not know the plan
  without one more Subscription call on every page, a behaviour change this run's idea does not
  name, so the chip shows the avatar and profile name only (and "Account" when no profile is
  selected). D-121.
- **A-2:** The game images on the catalog and game pages still come from placehold.co: the URLs
  are Catalog's seed data (D-23), not template references. Runs 31 and 32 replace them with
  covers served by the app; until then DESIGN.md rule 3 holds for every template and stylesheet
  but not for those images.
- **A-3:** The top bar's "Catalog" link is now "Browse" (DESIGN.md); no test or flow check
  asserts the old word.
- **A-4:** The acceptance script's AC-1 check piped `printf` into `grep -q` under `pipefail`,
  so a line that was present could count as missing (SIGPIPE); it now uses a here-string. The
  check contradicted the spec (it failed with `flow-check.sh` unchanged).
- **A-5:** The top-bar search form is labelled "Quick search", so the catalog page's own search
  form and it are distinct landmarks (axe `landmark-unique`, moderate, seen on the first scan).
