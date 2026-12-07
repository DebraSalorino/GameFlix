-- V7__entitlement_override.sql: a support override lets one user play one game until it expires,
-- without the subscription and tier conditions (docs/SPEC-R2.md sections 7.1 and 7.8;
-- REQ-ADM-005, 021, 022; D-74: it only grants, never blocks). Created by administrators (run 21).
CREATE TABLE `entitlement_override` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `user_id` bigint NOT NULL,
  `game_id` bigint NOT NULL,
  `reason` varchar(200) NOT NULL,
  `expires_at` datetime(6) NOT NULL,
  `created_by` bigint NOT NULL,
  `created_at` datetime(6) NOT NULL,
  PRIMARY KEY (`id`),
  KEY `ix_entitlement_override_user_game` (`user_id`, `game_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
