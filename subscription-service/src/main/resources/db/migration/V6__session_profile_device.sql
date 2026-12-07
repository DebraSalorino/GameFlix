-- V6__session_profile_device.sql: play sessions know which profile plays, on which device, and why
-- they ended (docs/SPEC-R2.md sections 7.1 and 7.6; REQ-ACC-039; REQ-ENT-015 to 023). All three are
-- empty for sessions from before release 2.
ALTER TABLE `play_session`
  ADD COLUMN `profile_id` bigint DEFAULT NULL,
  ADD COLUMN `device` varchar(200) DEFAULT NULL,
  ADD COLUMN `end_reason` varchar(30) DEFAULT NULL;
