# Assumptions: 32-cover-art

- **A-1 (resolver as a bean):** the spec had templates call `${@coverResolver.cover(...)}`.
  Thymeleaf 3.1 in this app refuses that inside `th:src` ("Instantiation of new objects and access
  to static classes or parameters is forbidden"). Instead `CoverResolver`'s methods are static
  and each game record (`GameSummary`, `GameDetail`, `FavoriteGame`, `PlayedGame`) has a
  `coverUrl()` method; templates write `${game.coverUrl()}`. `CoverResolverTest` was changed from
  `new CoverResolver().cover(...)` to `CoverResolver.cover(...)`, with no assertion changed.
- **A-2 (layout choice):** the spec first said both choices came from `floorMod(hash, …)` with
  different moduli; with 8 and 4 that ties the layout to the palette (8 covers, not 32). The spec
  now says `floorMod(hash / 8, 4)`; the test writer flagged this before implementation.
- **A-3 (Cache-Control text):** Spring's `CacheControl` writes `max-age=86400, public`; the spec
  fixes `public, max-age=86400`, so the header is set as text.
- **A-4 (200 KB):** at quality 80 `clockwork-greenhouse` was 239 KB; the script saves a cover
  again at quality 70, then 60, until it is under 200 KB (DESIGN.md "Covers"). The evidence shows
  the re-import.
- **A-5 (skip rule):** "newer than" in bash compares whole seconds, so a cover written in the
  same second as its original was imported again. The rule is "skip unless the original is newer".
- **A-6 (image check first):** a non-image named `notes.png` is reported under "Not images", so
  the picture check runs before the name check (AC-4).
- **A-7 (`object-position: top`):** the catalog cards are still 16:9 boxes until run 33, so the
  portrait covers are cropped there; `.cover` keeps their top, where the art is.
