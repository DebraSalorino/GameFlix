-- Subscription Service schema (schema: subscription). Output of SHOW CREATE TABLE for each
-- table, AUTO_INCREMENT counters removed. Documentation only (docs/SPEC.md section 3):
-- Hibernate creates these tables with ddl-auto=update. user_id and game_id have no foreign
-- key: users and games live in other services' schemas (SPEC section 11).

CREATE TABLE `plan` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `annual_price` decimal(10,2) NOT NULL,
  `concurrent_sessions` int NOT NULL,
  `monthly_price` decimal(10,2) NOT NULL,
  `name` varchar(50) NOT NULL,
  `tier_rank` int NOT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_plan_name` (`name`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci
;

CREATE TABLE `region_currency` (
  `region_code` varchar(2) NOT NULL,
  `currency_code` varchar(3) NOT NULL,
  PRIMARY KEY (`region_code`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci
;

CREATE TABLE `subscription` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `billing_interval` varchar(20) NOT NULL,
  `created_at` datetime(6) NOT NULL,
  `currency_code` varchar(3) NOT NULL,
  `period_end` datetime(6) DEFAULT NULL,
  `policy_version` varchar(20) NOT NULL,
  `status` varchar(20) NOT NULL,
  `user_id` bigint NOT NULL,
  `withdrawal_acknowledged_at` datetime(6) NOT NULL,
  `plan_id` bigint NOT NULL,
  PRIMARY KEY (`id`),
  KEY `FK8lkqdq029r91j37wwfkc4k5ci` (`plan_id`),
  CONSTRAINT `FK8lkqdq029r91j37wwfkc4k5ci` FOREIGN KEY (`plan_id`) REFERENCES `plan` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci
;

CREATE TABLE `play_session` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `ended_at` datetime(6) DEFAULT NULL,
  `game_id` bigint NOT NULL,
  `game_title` varchar(120) NOT NULL,
  `last_seen_at` datetime(6) NOT NULL,
  `started_at` datetime(6) NOT NULL,
  `user_id` bigint NOT NULL,
  PRIMARY KEY (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci
;

