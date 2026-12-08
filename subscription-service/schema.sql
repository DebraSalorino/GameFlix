-- Subscription Service schema (schema: subscription). Output of SHOW CREATE TABLE for each
-- table, AUTO_INCREMENT counters removed. Documentation only (docs/SPEC.md section 3):
-- (Originally created by Hibernate in release 1.) user_id and game_id have no foreign
-- key: users and games live in other services' schemas (SPEC section 11).
-- Since run 02-flyway (ADR-005) the tables are created by Flyway from
-- subscription-service/src/main/resources/db/migration/V1__init.sql and later V*__ files; this file is
-- documentation of the result and is regenerated whenever a migration changes the schema.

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
  `display_name` varchar(40) DEFAULT NULL,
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
  `canceled_at` datetime(6) DEFAULT NULL,
  `grace_started_at` datetime(6) DEFAULT NULL,
  `payment_method_status` varchar(20) NOT NULL DEFAULT 'OK',
  `version` bigint NOT NULL DEFAULT '0',
  PRIMARY KEY (`id`),
  KEY `FK8lkqdq029r91j37wwfkc4k5ci` (`plan_id`),
  KEY `ix_subscription_user_status` (`user_id`,`status`),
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
  `profile_id` bigint DEFAULT NULL,
  `device` varchar(200) DEFAULT NULL,
  `end_reason` varchar(30) DEFAULT NULL,
  PRIMARY KEY (`id`),
  KEY `ix_play_session_user_ended` (`user_id`,`ended_at`)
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

CREATE TABLE `entitlement_override` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `user_id` bigint NOT NULL,
  `game_id` bigint NOT NULL,
  `reason` varchar(200) NOT NULL,
  `expires_at` datetime(6) NOT NULL,
  `created_by` bigint NOT NULL,
  `created_at` datetime(6) NOT NULL,
  PRIMARY KEY (`id`),
  KEY `ix_entitlement_override_user_game` (`user_id`,`game_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci
;

CREATE TABLE `invoice` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `subscription_id` bigint NOT NULL,
  `user_id` bigint NOT NULL,
  `kind` varchar(20) NOT NULL,
  `amount` decimal(10,2) NOT NULL,
  `currency_code` varchar(3) NOT NULL,
  `outcome` varchar(20) NOT NULL,
  `created_at` datetime(6) NOT NULL,
  PRIMARY KEY (`id`),
  KEY `ix_invoice_user` (`user_id`),
  KEY `fk_invoice_subscription` (`subscription_id`),
  CONSTRAINT `fk_invoice_subscription` FOREIGN KEY (`subscription_id`) REFERENCES `subscription` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci
;

CREATE TABLE `pending_plan_change` (
  `subscription_id` bigint NOT NULL,
  `new_plan_id` bigint NOT NULL,
  `effective_at` datetime(6) NOT NULL,
  `created_at` datetime(6) NOT NULL,
  PRIMARY KEY (`subscription_id`),
  KEY `ix_pending_plan_change_plan` (`new_plan_id`),
  CONSTRAINT `fk_pending_plan_change_plan` FOREIGN KEY (`new_plan_id`) REFERENCES `plan` (`id`),
  CONSTRAINT `fk_pending_plan_change_subscription` FOREIGN KEY (`subscription_id`) REFERENCES `subscription` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci
;

