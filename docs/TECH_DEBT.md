# Technical debt

Each shortcut taken on purpose: what it is, why it was taken, what it costs if left, and how to
repay it.

| # | What | Why | Cost if left | How to repay |
|---|---|---|---|---|
| TD-01 | Tables are created by Hibernate `ddl-auto=update`; no Flyway migrations (D-05). | One fewer tool to learn and explain before Dec 8. | Schema changes are not versioned or reviewable; `update` never drops or renames a column, so the live schema can drift from the code. | Add Flyway to each service; use each module's `schema.sql` as `V1__init.sql`; switch `ddl-auto` to `validate`. |
| TD-02 | The integration tests of `auth-service` need a running MySQL (`auth_test` on port 3307); there are no integration tests for Catalog or Subscription. | The auth tests came from the graded repository; SPEC section 9 says unit tests must not need MySQL. | Repository queries and the real security filter chains of Catalog and Subscription are tested only by hand (curl evidence). | Add Testcontainers-based integration tests per service. |
| TD-03 | `ddl-auto=update` adds `users.region` but does not make an existing `users.email` nullable or change an existing `role` ENUM to VARCHAR (D-32). | Only the fresh Compose volume is used in this build. | Pointing the service at the old Module 4 `auth` database would fail legacy registration (email NOT NULL). | Flyway migration `V2__region_and_nullable_email.sql` (TD-01), or `ALTER TABLE` by hand. |
