-- V4__favorite.sql: each profile's favorite games (docs/SPEC-R2.md section 6.2; REQ-CAT-012,
-- 013). profile_id and user_id come from the Auth Service's token; there is no foreign key to
-- them because Auth keeps its own database (docs/architecture.md: one schema per service).
CREATE TABLE `favorite` (
  `profile_id` bigint NOT NULL,
  `game_id` bigint NOT NULL,
  `user_id` bigint NOT NULL,
  `created_at` datetime(6) NOT NULL,
  PRIMARY KEY (`profile_id`, `game_id`),
  KEY `ix_favorite_user_profile` (`user_id`, `profile_id`),
  KEY `ix_favorite_game` (`game_id`),
  CONSTRAINT `fk_favorite_game` FOREIGN KEY (`game_id`) REFERENCES `game` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
