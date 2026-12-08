-- V8__user_id_indexes.sql: indexes for the two tables whose user_id column had none (run 29,
-- D-111; TD-28). Without them every session start read the whole play_session table to count the
-- user's active sessions (docs/PERFORMANCE.md). Every other user_id column in the three schemas
-- already leads an index.

-- Serves findByUserIdAndEndedAtIsNullOrderByStartedAtDesc (the session limit, condition 5) and
-- findByUserIdOrderByStartedAtDesc (the account page, the export).
CREATE INDEX `ix_play_session_user_ended` ON `play_session` (`user_id`, `ended_at`);

-- Serves findByUserIdAndStatus (conditions 1 to 4, checkout) and findByUserIdOrderByIdDesc
-- (the current subscription, billing history).
CREATE INDEX `ix_subscription_user_status` ON `subscription` (`user_id`, `status`);
