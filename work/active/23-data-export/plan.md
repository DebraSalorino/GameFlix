# Plan: 23-data-export

| Step | What | Files |
|---|---|---|
| 1 | Catalog and Subscription: `GET /api/v1/me/export` (export services, DTOs, repository queries by user id). | catalog, subscription |
| 2 | Auth: V9 `data_export`, entity, locked lookup, `SubscriptionClient`, `CatalogClient.exportMyData`, `DataExportService`, controller, public download path, 503 handler, Compose and property. | auth, compose |
| 3 | Web: `ExportLink`, client calls, `DataExportPageController` (link page and pass-through download, 410 page), account page section. | web |
| 4 | Flow check, records, schema.sql. | scripts, records |
