# Plan: 18-sessions-and-heartbeat

| Step | What | Files |
|---|---|---|
| 1 | V6 (profile, device, end reason); `PlaySession` ctor/end/seen; repository stale query; `CatalogClient.recordPlay`; `EntitlementService` start (profile, device, history), `heartbeat`, `closeStale`, `endAllSessions`, shared conditions 1–4; `LifecycleJob` calls `closeStale`; controller endpoints. | subscription |
| 2 | Web: DTOs, client, `deviceFrom`, play → `/profiles` on 409, heartbeat route, `heartbeat.js`, play page tag, account sessions table. | web |
| 3 | Flow check, records. | scripts, records |
