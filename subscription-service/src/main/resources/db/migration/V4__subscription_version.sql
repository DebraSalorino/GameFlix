-- V4__subscription_version.sql: optimistic locking for subscriptions (run 16 review). The lifecycle
-- job and the user's own actions (cancel, pay, payment-method switch) can change the same row at
-- the same moment; Hibernate adds 1 to version on every update and refuses a save based on an
-- older version, so one change can no longer silently overwrite the other.
ALTER TABLE `subscription`
  ADD COLUMN `version` bigint NOT NULL DEFAULT 0;
