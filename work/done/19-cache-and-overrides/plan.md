# Plan: 19-cache-and-overrides

| Step | What | Files |
|---|---|---|
| 1 | `CatalogClient` cache (Clock, cache-seconds, map), test constructor; property. | subscription |
| 2 | V7 `entitlement_override`; entity and repository; `EntitlementService.hasOverride`, conditions 1–2 skipped with an override, session limit 1 without a plan. | subscription |
| 3 | Flow check (stop/start catalog-service), records, TD-08, KNOWN_LIMITATIONS. | scripts, records |
