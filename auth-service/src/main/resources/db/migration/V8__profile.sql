-- V8__profile.sql: profiles inside an account (docs/SPEC-R2.md sections 4.1 and 4.4;
-- REQ-ACC-032 to 037). Up to five per account; every account has at least one.
CREATE TABLE `profile` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `user_id` bigint NOT NULL,
  `name` varchar(30) NOT NULL,
  `avatar_id` varchar(20) NOT NULL,
  `created_at` datetime(6) NOT NULL,
  PRIMARY KEY (`id`),
  KEY `ix_profile_user` (`user_id`),
  CONSTRAINT `fk_profile_user` FOREIGN KEY (`user_id`) REFERENCES `users` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- Every account that already exists gets one profile named after its username, with the
-- default avatar (SPEC-R2 4.1: "also inserts one profile ... for every existing user").
INSERT INTO `profile` (`user_id`, `name`, `avatar_id`, `created_at`)
SELECT `id`, LEFT(`username`, 30), 'avatar-1', UTC_TIMESTAMP(6) FROM `users`;
