-- V5__play_history.sql: what each profile has played (docs/SPEC-R2.md section 6.3; REQ-CAT-007,
-- 008). One row per profile and game; play_count goes up by one per play. profile_id and
-- user_id come from Auth's token (no foreign key: Auth keeps its own database).
CREATE TABLE `play_history` (
  `profile_id` bigint NOT NULL,
  `game_id` bigint NOT NULL,
  `user_id` bigint NOT NULL,
  `first_played_at` datetime(6) NOT NULL,
  `last_played_at` datetime(6) NOT NULL,
  `play_count` int NOT NULL,
  PRIMARY KEY (`profile_id`, `game_id`),
  KEY `ix_play_history_user_profile` (`user_id`, `profile_id`),
  KEY `ix_play_history_game` (`game_id`),
  CONSTRAINT `fk_play_history_game` FOREIGN KEY (`game_id`) REFERENCES `game` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
