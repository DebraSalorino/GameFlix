# Assumptions: 22-audit-viewer

1. **Exact paging across services:** for "all", merged page N is built from pages 0 to N of each
   service (one service may hold every recent row). Deep pages cost N + 1 calls per service; the
   demo log is small (KNOWN_LIMITATIONS).
2. **Equal times** are ordered by service name, then id descending, so a page never reshuffles.
3. **"Grouped"** means a row whose correlation id equals the row just above is marked "same request"
   (badge and class `audit-same-request`); rows of one request are usually adjacent in time.
4. **Only an outage hides a service** (`ResourceAccessException`, 5xx), named in the notice; a 401 or
   other error goes to `ServiceErrorHandler` (the lesson of run 21's review).
5. **An unknown `service` value means all; a negative page means 0.**
6. **Before/after are shown as their JSON text** in `<code>`, escaped by `th:text`.
7. **Tests written first and seen failing** (compile errors only on contract symbols; acceptance 3 of
   16 before the code).
8. **After the review:** a service's pages stop at its first empty page (a real service answers
   empty past its end), so a huge page number costs one extra call per service.
