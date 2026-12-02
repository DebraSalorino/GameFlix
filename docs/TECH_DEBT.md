# Technical debt

Each shortcut taken on purpose: what it is, why it was taken, what it costs if left, and how to
repay it.

| # | What | Why | Cost if left | How to repay |
|---|---|---|---|---|
| TD-01 | Tables are created by Hibernate `ddl-auto=update`; no Flyway migrations (D-05). | One fewer tool to learn and explain before Dec 8. | Schema changes are not versioned or reviewable; `update` never drops or renames a column, so the live schema can drift from the code. | Add Flyway to each service; use each module's `schema.sql` as `V1__init.sql`; switch `ddl-auto` to `validate`. |
| TD-02 | The integration tests of `auth-service` need a running MySQL (`auth_test` on port 3307); there are no integration tests for Catalog or Subscription. | The auth tests came from the graded repository; SPEC section 9 says unit tests must not need MySQL. | Repository queries and the real security filter chains of Catalog and Subscription are tested only by hand (curl evidence). | Add Testcontainers-based integration tests per service. |
| TD-03 | `ddl-auto=update` adds `users.region` but does not make an existing `users.email` nullable or change an existing `role` ENUM to VARCHAR (D-32). | Only the fresh Compose volume is used in this build. | Pointing the service at the old Module 4 `auth` database would fail legacy registration (email NOT NULL). | Flyway migration `V2__region_and_nullable_email.sql` (TD-01), or `ALTER TABLE` by hand. |
| TD-04 | Publisher and developer are plain strings on `game`; the ERD's `company` table is not built (D-20). | SPEC section 6. | Departs from the 3NF ERD: a company's name is repeated on every game and can be spelled two ways. | Add `company` with `game.publisher_id` and `developer_id` foreign keys; migrate the strings. |
| TD-05 | Catalog search loads every game and filters and pages in Java (D-36); `genres` and `permittedRegions` are loaded eagerly (one extra query per game). | Keeps the rules unit-testable with a mocked repository; 12 games. | Slow with thousands of games: every search reads the whole table. | Move the filters into a Spring Data `Specification` with a `Pageable`; keep `isVisible` as the single source of the rule (also used for the detail page). |
