# Result: 10-profiles-pages

**Status:** done · SPEC-R2 8.2, 8.4; D-90

## What was built
- "Who's playing?" picker after sign-in with two or more profiles; selecting replaces the access
  cookie (with the new refresh token when one was just rotated).
- `/account/profiles`: create, rename, avatar (eight CSS colours, announced by colour name),
  delete with a confirmation page; Auth's messages under the form; deleting the profile in use
  goes back to the picker.
- Navigation: selected profile's avatar and name, "Switch profile", "Profiles".
- `ProfileCheck.hasSelectedProfile`: the "needs a profile" check for later pages.
- Flow check: 10 new checks (79). Tests: 257 → 292.

## For Debra to check (browser)
- The picker and the management page look right; keyboard and screen reader read the avatar radios as colours.

## Final verify output
```
== 1/4 MySQL for the auth integration tests ==
== 2/4 Tests: compile, unit tests, integration tests, package ==
== 3/4 Build the JARs and start the whole stack ==
== 4/4 End-to-end flow check ==
TOTAL: 79 passed, 0 failed
VERIFY FULL: PASS
```
Acceptance: `TOTAL: 14 passed, 0 failed, 0 skipped`.

## Known gaps
- Two extra Auth calls per signed-in page (TD-19); a profile deleted elsewhere stays selected up to 15 minutes.
