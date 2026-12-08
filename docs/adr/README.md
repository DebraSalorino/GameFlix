# Architecture decision records

Each record states one architectural decision: the situation, the choice, and what follows from
it. The numbers in brackets point to `DECISION_LOG.md`, which holds every decision (big and small)
and who proposed it. ADR-001 to ADR-004 were accepted by Debra (ADR-002 on 2026-11-30, the others on
2026-12-03); ADR-004 is now superseded by ADR-005 (release 2, D-65), whose details in D-80 are pending review.

| ADR | Decision | Status |
|---|---|---|
| [ADR-001](ADR-001-self-verified-tokens.md) | Services verify the JWT themselves with a shared secret | Accepted (D-10) |
| [ADR-002](ADR-002-simulated-checkout.md) | Simulated checkout instead of Stripe | Accepted (D-02) |
| [ADR-003](ADR-003-server-rendered-frontend-cookie.md) | Server-rendered Thymeleaf frontend; token in an HttpOnly cookie | Accepted (D-06, D-49) |
| [ADR-004](ADR-004-hibernate-schema-no-flyway.md) | Hibernate creates the tables; `schema.sql` documents them; Flyway later | Superseded by ADR-005 |
| [ADR-005](ADR-005-flyway-migrations.md) | Flyway migrations create every table; Hibernate only validates | Accepted (D-65; SPEC-R2 section 3.1) |
| [ADR-006](ADR-006-refresh-tokens.md) | Rotating refresh tokens in families; two HttpOnly cookies | Accepted in principle (D-65); details D-85 pending |
| [ADR-008](ADR-008-service-tokens.md) | 60-second SERVICE tokens, accepted only on `/api/v1/internal/**` | Proposed (D-71, pending review) |
