# Architecture decision records

Each record states one architectural decision: the situation, the choice, and what follows from
it. The numbers in brackets point to `DECISION_LOG.md`, which holds every decision (big and small)
and who proposed it. "Proposed" means Debra has not yet accepted the matching log entry.

| ADR | Decision | Status |
|---|---|---|
| [ADR-001](ADR-001-self-verified-tokens.md) | Services verify the JWT themselves with a shared secret | Proposed (D-10) |
| [ADR-002](ADR-002-simulated-checkout.md) | Simulated checkout instead of Stripe | Accepted (D-02) |
| [ADR-003](ADR-003-server-rendered-frontend-cookie.md) | Server-rendered Thymeleaf frontend; token in an HttpOnly cookie | Proposed (D-06, D-49) |
| [ADR-004](ADR-004-hibernate-schema-no-flyway.md) | Hibernate creates the tables; `schema.sql` documents them; Flyway later | Proposed (D-05) |
