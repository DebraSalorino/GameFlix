-- Output of: SHOW CREATE TABLE users;  (schema: auth), AUTO_INCREMENT counter removed.
-- Documentation only (docs/SPEC.md section 3). (Originally created by Hibernate in release 1.)
-- Final-build changes (SPEC section 5): region added, email nullable, role a VARCHAR (rule E-4).
-- The table collation utf8mb4_0900_ai_ci ignores letter case, so uk_users_username also refuses
-- "Debra_S" when "debra_s" exists.
-- Since run 02-flyway (ADR-005) the tables are created by Flyway from
-- auth-service/src/main/resources/db/migration/V1__init.sql and later V*__ files; this file is
-- documentation of the result and is regenerated whenever a migration changes the schema.

CREATE TABLE `users` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `created_at` datetime(6) NOT NULL,
  `email` varchar(254) DEFAULT NULL,
  `password` varchar(255) NOT NULL,
  `region` varchar(2) NOT NULL DEFAULT 'US',
  `role` varchar(20) NOT NULL,
  `username` varchar(30) NOT NULL,
  `failed_login_count` int NOT NULL DEFAULT '0',
  `failed_login_window_start` datetime(6) DEFAULT NULL,
  `locked_until` datetime(6) DEFAULT NULL,
  `version` bigint NOT NULL DEFAULT '0',
  `marketing_consent_at` datetime(6) DEFAULT NULL,
  `marketing_consent_policy_version` varchar(20) DEFAULT NULL,
  `marketing_consent_withdrawn_at` datetime(6) DEFAULT NULL,
  `status` varchar(20) NOT NULL DEFAULT 'ACTIVE',
  `deletion_requested_at` datetime(6) DEFAULT NULL,
  `recovery_code_hash` char(64) DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_users_username` (`username`),
  UNIQUE KEY `uk_users_email` (`email`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci
;

CREATE TABLE `audit_log` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `occurred_at` datetime(6) NOT NULL,
  `actor_user_id` bigint DEFAULT NULL,
  `actor_role` varchar(20) NOT NULL,
  `action` varchar(60) NOT NULL,
  `resource_type` varchar(40) NOT NULL,
  `resource_id` varchar(64) DEFAULT NULL,
  `outcome` varchar(20) NOT NULL,
  `source_ip` varchar(45) DEFAULT NULL,
  `correlation_id` varchar(64) DEFAULT NULL,
  `before_json` text,
  `after_json` text,
  PRIMARY KEY (`id`),
  KEY `ix_audit_log_occurred_at` (`occurred_at`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci
;

CREATE TABLE `data_export` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `user_id` bigint NOT NULL,
  `token_hash` char(64) NOT NULL,
  `payload` longtext NOT NULL,
  `created_at` datetime(6) NOT NULL,
  `expires_at` datetime(6) NOT NULL,
  `used_at` datetime(6) DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_data_export_token_hash` (`token_hash`),
  KEY `ix_data_export_user` (`user_id`),
  CONSTRAINT `fk_data_export_user` FOREIGN KEY (`user_id`) REFERENCES `users` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci
;

CREATE TABLE `profile` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `user_id` bigint NOT NULL,
  `name` varchar(30) NOT NULL,
  `avatar_id` varchar(20) NOT NULL,
  `created_at` datetime(6) NOT NULL,
  PRIMARY KEY (`id`),
  KEY `ix_profile_user` (`user_id`),
  CONSTRAINT `fk_profile_user` FOREIGN KEY (`user_id`) REFERENCES `users` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci
;

CREATE TABLE `refresh_token` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `user_id` bigint NOT NULL,
  `family_id` varchar(36) NOT NULL,
  `token_hash` char(64) NOT NULL,
  `selected_profile_id` bigint DEFAULT NULL,
  `created_at` datetime(6) NOT NULL,
  `expires_at` datetime(6) NOT NULL,
  `used_at` datetime(6) DEFAULT NULL,
  `revoked_at` datetime(6) DEFAULT NULL,
  `version` bigint NOT NULL DEFAULT '0',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_refresh_token_hash` (`token_hash`),
  KEY `ix_refresh_token_family` (`family_id`),
  KEY `ix_refresh_token_user` (`user_id`),
  CONSTRAINT `fk_refresh_token_user` FOREIGN KEY (`user_id`) REFERENCES `users` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci
;

