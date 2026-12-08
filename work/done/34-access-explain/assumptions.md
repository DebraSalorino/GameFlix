# Assumptions: 34-access-explain

- **A-1 (region names):** the idea says region names come from stored names, but Subscription
  stored only codes. `V9__region_display_name.sql` adds `region_currency.display_name`
  (nullable, filled for US, EU, UK; `DataSeeder` writes the same names on an empty table); a
  missing name shows the code.
- **A-2 (test class):** the explain tests are in a new `AccessExplainTest`, not inside
  `EntitlementServiceTest` (the idea's "Done when 2"); same mocks and fixed clock.
- **A-3 (SESSIONS wording):** the idea's example "0 of 0" is written "0 of 0 in use", the format of
  its first example ("1 of 2 in use").
- **A-4 (override without a plan):** the SESSIONS line uses the play rule's limit of 1
  (`sessionLimit(null)`, SPEC-R2 7.8): "0 of 1 in use".
- **A-5 (fixture change):** `EntitlementService` gains `RegionCurrencyRepository`, last;
  `EntitlementServiceTest` and `SubscriptionServiceTest` pass a mock (no assertion changed).
- **A-6 (DRAFT game):** "404 for a DRAFT game" is Catalog's rule (unpublished games are 404 to
  the access-rules call); the web-slice test proves the 404 passes through.
