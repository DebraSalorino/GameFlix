-- V10__account_deletion.sql: account deletion with a recovery period (docs/SPEC-R2.md sections
-- 4.1 and 4.6; REQ-DAT-008 to 010, 012 to 015). Existing accounts are ACTIVE. Only the SHA-256 of
-- the recovery code is stored.
ALTER TABLE `users`
  ADD COLUMN `status` varchar(20) NOT NULL DEFAULT 'ACTIVE',
  ADD COLUMN `deletion_requested_at` datetime(6) DEFAULT NULL,
  ADD COLUMN `recovery_code_hash` char(64) DEFAULT NULL;
