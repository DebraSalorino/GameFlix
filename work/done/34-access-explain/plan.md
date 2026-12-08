# Plan: 34-access-explain

1. Acceptance tests (subagent). Commit.
2. DTOs `AccessCondition`, `AccessCheckResponse`; `EntitlementService.explain` with the shared
   condition methods (`countActiveSessions` extracted); override expiry query;
   `RegionCurrency.displayName`, `V9__region_display_name.sql`, `DataSeeder` names.
3. `AccessCheckController`; OpenAPI path `checkAccess`; flow check `check_access_check`.
4. schema.sql regenerated; walkthrough; quick then full verify; review; records; merge.
