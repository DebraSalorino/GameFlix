-- V7__marketing_consent.sql: the marketing-consent record (docs/SPEC-R2.md sections 4.1 and 4.5;
-- REQ-DAT-016 to 019; REQ-CMP-004 to 006). When consent was given and under which policy
-- version, and when it was withdrawn. GameFlix sends no marketing email at all (REQ-DAT-019).
ALTER TABLE `users`
  ADD COLUMN `marketing_consent_at` datetime(6) DEFAULT NULL,
  ADD COLUMN `marketing_consent_policy_version` varchar(20) DEFAULT NULL,
  ADD COLUMN `marketing_consent_withdrawn_at` datetime(6) DEFAULT NULL;
