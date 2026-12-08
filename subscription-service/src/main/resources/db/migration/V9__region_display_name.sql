-- V9__region_display_name.sql: a readable name for each region (run 34), for the access
-- explanation's REGION line ("Available in the European Union"). Nullable: a region without a
-- name shows its code. On an empty table (a fresh database) DataSeeder writes the same names.
ALTER TABLE `region_currency` ADD COLUMN `display_name` VARCHAR(40) NULL;

UPDATE `region_currency` SET `display_name` = 'the United States' WHERE `region_code` = 'US';
UPDATE `region_currency` SET `display_name` = 'the European Union' WHERE `region_code` = 'EU';
UPDATE `region_currency` SET `display_name` = 'the United Kingdom' WHERE `region_code` = 'UK';
