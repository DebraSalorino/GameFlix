-- V2__audit_log.sql: the append-only audit log (docs/SPEC-R2.md section 3.2; REQ-ADM-024,
-- REQ-CMP-009, 010). Written only by AuditService.record; the code offers no update or delete
-- (D-73). before_json and after_json hold only the changed fields, never a password, hash or token.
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
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
