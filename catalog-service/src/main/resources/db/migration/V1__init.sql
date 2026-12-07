-- V1__init.sql: the release 1 tables of catalog-service (docs/SPEC-R2.md section 3.1, ADR-005).
-- Copied unchanged from catalog-service/schema.sql, which was the output of SHOW CREATE TABLE on the
-- database Hibernate created in release 1. Flyway runs this file on an empty database; on a
-- release 1 database it is skipped by the baseline (application.properties).
-- Never edit this file after it is committed: every later change is a new V2__, V3__ ... file.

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
  `tier_rank` int NOT NULL,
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
