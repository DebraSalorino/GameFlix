-- Catalog Service schema (schema: catalog). Output of SHOW CREATE TABLE for each table,
-- AUTO_INCREMENT counters removed. Documentation only (docs/SPEC.md section 3); originally
-- created by Hibernate in release 1, now the content of V1__init.sql. Foreign keys stay inside
-- this schema only.
-- Since run 02-flyway (ADR-005) the tables are created by Flyway from
-- catalog-service/src/main/resources/db/migration/V1__init.sql and later V*__ files; this file is
-- documentation of the result and is regenerated whenever a migration changes the schema.

CREATE TABLE `genre` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `name` varchar(50) NOT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_genre_name` (`name`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci
;

CREATE TABLE `game` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `cover_image` varchar(255) NOT NULL,
  `developer` varchar(120) NOT NULL,
  `license_end` datetime(6) NOT NULL,
  `license_start` datetime(6) NOT NULL,
  `long_description` text NOT NULL,
  `publisher` varchar(120) NOT NULL,
  `release_date` date NOT NULL,
  `short_description` varchar(255) NOT NULL,
  `slug` varchar(120) NOT NULL,
  `status` varchar(20) NOT NULL,
  `title` varchar(120) NOT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_game_slug` (`slug`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci
;

CREATE TABLE `game_genre` (
  `game_id` bigint NOT NULL,
  `genre_id` bigint NOT NULL,
  PRIMARY KEY (`game_id`,`genre_id`),
  KEY `FKfgiexxwmferkxqbwbjs989ea9` (`genre_id`),
  CONSTRAINT `FKfgiexxwmferkxqbwbjs989ea9` FOREIGN KEY (`genre_id`) REFERENCES `genre` (`id`),
  CONSTRAINT `FKj47t9lfhtj14lsg346bo3vujv` FOREIGN KEY (`game_id`) REFERENCES `game` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci
;

CREATE TABLE `game_region` (
  `game_id` bigint NOT NULL,
  `region_code` varchar(2) NOT NULL,
  PRIMARY KEY (`game_id`,`region_code`),
  CONSTRAINT `FKt0ot1od09lc7ayjtkw8eplo9q` FOREIGN KEY (`game_id`) REFERENCES `game` (`id`)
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

CREATE TABLE `favorite` (
  `profile_id` bigint NOT NULL,
  `game_id` bigint NOT NULL,
  `user_id` bigint NOT NULL,
  `created_at` datetime(6) NOT NULL,
  PRIMARY KEY (`profile_id`,`game_id`),
  KEY `ix_favorite_user_profile` (`user_id`,`profile_id`),
  KEY `ix_favorite_game` (`game_id`),
  CONSTRAINT `fk_favorite_game` FOREIGN KEY (`game_id`) REFERENCES `game` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci
;

CREATE TABLE `play_history` (
  `profile_id` bigint NOT NULL,
  `game_id` bigint NOT NULL,
  `user_id` bigint NOT NULL,
  `first_played_at` datetime(6) NOT NULL,
  `last_played_at` datetime(6) NOT NULL,
  `play_count` int NOT NULL,
  PRIMARY KEY (`profile_id`,`game_id`),
  KEY `ix_play_history_user_profile` (`user_id`,`profile_id`),
  KEY `ix_play_history_game` (`game_id`),
  CONSTRAINT `fk_play_history_game` FOREIGN KEY (`game_id`) REFERENCES `game` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci
;

CREATE TABLE `tier_schedule` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `game_id` bigint NOT NULL,
  `tier_rank` int NOT NULL,
  `effective_from` datetime(6) NOT NULL,
  `created_at` datetime(6) NOT NULL,
  PRIMARY KEY (`id`),
  KEY `ix_tier_schedule_game` (`game_id`),
  CONSTRAINT `fk_tier_schedule_game` FOREIGN KEY (`game_id`) REFERENCES `game` (`id`),
  CONSTRAINT `ck_tier_schedule_rank` CHECK ((`tier_rank` between 1 and 3))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci
;

