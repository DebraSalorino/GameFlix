-- V1__init.sql: the release 1 tables of auth-service (docs/SPEC-R2.md section 3.1, ADR-005).
-- Copied unchanged from auth-service/schema.sql, which was the output of SHOW CREATE TABLE on the
-- database Hibernate created in release 1. Flyway runs this file on an empty database; on a
-- release 1 database it is skipped by the baseline (application.properties).
-- Never edit this file after it is committed: every later change is a new V2__, V3__ ... file.

CREATE TABLE `users` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `created_at` datetime(6) NOT NULL,
  `email` varchar(254) DEFAULT NULL,
  `password` varchar(255) NOT NULL,
  `region` varchar(2) NOT NULL DEFAULT 'US',
  `role` varchar(20) NOT NULL,
  `username` varchar(30) NOT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_users_username` (`username`),
  UNIQUE KEY `uk_users_email` (`email`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
