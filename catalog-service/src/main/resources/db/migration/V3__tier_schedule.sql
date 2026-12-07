-- V3__tier_schedule.sql: a game's tier can change over time (docs/SPEC-R2.md section 6.1;
-- REQ-CAT-003, 022). The current tier is the entry with the latest effective_from not after now.
CREATE TABLE `tier_schedule` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `game_id` bigint NOT NULL,
  `tier_rank` int NOT NULL,
  `effective_from` datetime(6) NOT NULL,
  `created_at` datetime(6) NOT NULL,
  PRIMARY KEY (`id`),
  KEY `ix_tier_schedule_game` (`game_id`),
  CONSTRAINT `fk_tier_schedule_game` FOREIGN KEY (`game_id`) REFERENCES `game` (`id`),
  CONSTRAINT `ck_tier_schedule_rank` CHECK (`tier_rank` BETWEEN 1 AND 3)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- Every existing game keeps its tier: one entry in effect since 2000-01-01.
INSERT INTO `tier_schedule` (`game_id`, `tier_rank`, `effective_from`, `created_at`)
SELECT `id`, `tier_rank`, '2000-01-01 00:00:00', UTC_TIMESTAMP(6) FROM `game`;

-- The schedule replaces the fixed column (rule E-2: only GameService.currentTierRank reads tiers).
ALTER TABLE `game` DROP COLUMN `tier_rank`;
