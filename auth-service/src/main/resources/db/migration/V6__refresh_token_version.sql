-- V6__refresh_token_version.sql: optimistic locking for refresh tokens (run 06 review). Two
-- requests that use the same token at the same moment cannot both succeed: the second save is
-- refused because the row's version changed, and RefreshTokenService treats it as reuse.
ALTER TABLE `refresh_token`
  ADD COLUMN `version` bigint NOT NULL DEFAULT 0;
