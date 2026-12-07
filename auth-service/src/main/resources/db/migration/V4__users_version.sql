-- V4__users_version.sql: optimistic locking for users (run 05 review). Hibernate increases
-- `version` on every update and refuses to save a row that changed since it was read, so two
-- parallel failed logins can no longer overwrite each other's count or erase a lock.
ALTER TABLE `users`
  ADD COLUMN `version` bigint NOT NULL DEFAULT 0;
