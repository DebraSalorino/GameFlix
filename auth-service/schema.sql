-- Output of: SHOW CREATE TABLE users;  (schema: auth), AUTO_INCREMENT counter removed.
-- Documentation only (docs/SPEC.md section 3). Hibernate creates this table with ddl-auto=update.
-- Final-build changes (SPEC section 5): region added, email nullable, role a VARCHAR (rule E-4).
-- The table collation utf8mb4_0900_ai_ci ignores letter case, so uk_users_username also refuses
-- "Debra_S" when "debra_s" exists.
CREATE TABLE `users` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `created_at` datetime(6) NOT NULL,
  `email` varchar(254) DEFAULT NULL,
  `password` varchar(255) NOT NULL,
  `region` varchar(2) NOT NULL DEFAULT 'US',
  `role` varchar(20) NOT NULL,
  `username` varchar(30) NOT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_users_username` (`username`),
  UNIQUE KEY `uk_users_email` (`email`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
