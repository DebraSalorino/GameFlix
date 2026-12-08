# Assumptions: 23-data-export

1. **The download link points at the web app** (`/exports/{token}`), which fetches the file from Auth:
   the browser never needs Auth's address. Auth's own `GET /api/v1/exports/{token}` stays public as
   the spec says.
2. **One answer (410) for unknown, used and expired links**, so a guess learns nothing.
3. **Two downloads at the same moment:** the row is read with `SELECT ... FOR UPDATE`, so only one
   succeeds.
4. **`EXPORT_DOWNLOADED`'s actor is the export's owner (role USER):** nobody is signed in for a download.
5. **The account part is built field by field** (id, username, email, region, role, createdAt), so
   the password hash, row version and lock fields never enter the document.
6. **Catalog and Subscription are asked before anything is stored**; either failing → 503, no row.
7. **The export covers every profile** of the account; no profile needs to be selected.
8. **The 503 message is fixed text in the handler**, not the exception's message.
9. **Tests written first and seen failing** (compile errors only on contract symbols; acceptance 3 of
   34 before the code).
10. **After the review:** `AuthApiTests` and `ProfileApiTests` now delete `data_export` rows before
    users (fixture only, no assertion changed); `DataExportApiTests` no longer prints responses (the
    token would reach the build log).
