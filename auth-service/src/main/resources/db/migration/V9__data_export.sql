-- V9__data_export.sql: one-time data exports (docs/SPEC-R2.md sections 3.1 and 4.6;
-- REQ-DAT-001 to 003, 005 to 007). The document is stored as JSON text; only the SHA-256 of the
-- download token is kept, so the database alone cannot be used to download an export.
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
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
