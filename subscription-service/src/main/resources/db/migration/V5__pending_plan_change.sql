-- V5__pending_plan_change.sql: a downgrade scheduled for the end of the period (docs/SPEC-R2.md
-- sections 7.1 and 7.5; REQ-SUB-034 to 039). subscription_id is both the primary key and the
-- foreign key, so a subscription can hold at most one pending change; a new one replaces it.
CREATE TABLE `pending_plan_change` (
  `subscription_id` bigint NOT NULL,
  `new_plan_id` bigint NOT NULL,
  `effective_at` datetime(6) NOT NULL,
  `created_at` datetime(6) NOT NULL,
  PRIMARY KEY (`subscription_id`),
  KEY `ix_pending_plan_change_plan` (`new_plan_id`),
  CONSTRAINT `fk_pending_plan_change_subscription` FOREIGN KEY (`subscription_id`) REFERENCES `subscription` (`id`),
  CONSTRAINT `fk_pending_plan_change_plan` FOREIGN KEY (`new_plan_id`) REFERENCES `plan` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
