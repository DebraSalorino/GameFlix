# Assumptions: 03-audit-and-correlation

1. **`record` refuses secrets instead of silently dropping them.** A key containing `password`,
   `hash`, `token` or `secret` (any case) throws `IllegalArgumentException` and nothing is saved:
   such a call is a programming error that a test should catch, not data to hide. (D-81)
2. **The audit page size is 1 to 50, default 50.** SPEC-R2 says "50 per page". (D-81)
3. **An incoming `X-Correlation-Id` is kept only if it is 1 to 64 letters, digits or hyphens**,
   and an `X-Forwarded-For` entry only if it is shaped like an IP address, so the headers cannot
   inject line breaks or markup into the log. (D-81)
4. **Auth gains the `/api/v1/admin/**` → ADMIN rule now** (SPEC-R2 4.7 names it) because its audit
   endpoint lives there, plus a `Clock` bean, which Catalog and Subscription already had.
5. **The audit classes sit in each service's base package** (records in `dto`), like the rest of
   the code; the frontend interceptor is used by all three clients.
6. **Services do not forward the headers to each other yet.** idea.md: "Auth forwards both headers
   on its own outgoing calls once it has any"; Subscription → Catalog forwarding was not asked for.
