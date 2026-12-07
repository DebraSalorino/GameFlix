-- V5__refresh_token.sql: rotating refresh tokens (docs/SPEC-R2.md sections 4.1 and 4.3;
-- REQ-SEC-003 to 005; ADR-006). Only the SHA-256 hash of each token is stored. Tokens of one
-- login share a family_id; reusing a used token revokes the whole family.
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
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_refresh_token_hash` (`token_hash`),
  KEY `ix_refresh_token_family` (`family_id`),
  KEY `ix_refresh_token_user` (`user_id`),
  CONSTRAINT `fk_refresh_token_user` FOREIGN KEY (`user_id`) REFERENCES `users` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
