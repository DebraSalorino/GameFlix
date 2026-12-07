-- V3__lockout.sql: account lockout after repeated failed logins (docs/SPEC-R2.md section 4.2;
-- REQ-ACC-023, 025; D-69). AuthService counts failures inside a time window and sets
-- locked_until; while it is ahead every password login for the account is refused.
ALTER TABLE `users`
  ADD COLUMN `failed_login_count` int NOT NULL DEFAULT 0,
  ADD COLUMN `failed_login_window_start` datetime(6) DEFAULT NULL,
  ADD COLUMN `locked_until` datetime(6) DEFAULT NULL;
