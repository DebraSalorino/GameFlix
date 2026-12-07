-- V3__subscription_states.sql: the subscription lifecycle (docs/SPEC-R2.md section 7.1; REQ-SUB-009,
-- 029, 030, 032). Statuses stay text (rule E-4), so GRACE, PAST_DUE and CANCELED need no schema
-- change; three columns record when a subscription was canceled, when its grace period started,
-- and whether the (simulated) payment method works.
ALTER TABLE `subscription`
  ADD COLUMN `canceled_at` datetime(6) DEFAULT NULL,
  ADD COLUMN `grace_started_at` datetime(6) DEFAULT NULL,
  ADD COLUMN `payment_method_status` varchar(20) NOT NULL DEFAULT 'OK';

-- One row per charge: the first payment (INITIAL), renewals and upgrades (runs 16 and 17).
-- Money is DECIMAL, never a floating-point number.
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
  CONSTRAINT `fk_invoice_subscription` FOREIGN KEY (`subscription_id`) REFERENCES `subscription` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
