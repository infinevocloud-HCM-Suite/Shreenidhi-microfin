-- Synthetic legacy fixture mirroring Dump20261218.sql DDL (100% made-up data; zero real PII or secrets).

CREATE TABLE `states` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `created_at` datetime(6) NOT NULL,
  `created_by` varchar(255) NOT NULL,
  `state_id` varchar(255) DEFAULT NULL,
  `state_name` varchar(255) NOT NULL,
  `updated_at` datetime(6) DEFAULT NULL,
  `updated_by` varchar(255) DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_state_id` (`state_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `region` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `created_at` datetime(6) DEFAULT NULL,
  `created_by` varchar(255) DEFAULT NULL,
  `region_id` varchar(255) DEFAULT NULL,
  `region_name` varchar(255) NOT NULL,
  `updated_at` datetime(6) DEFAULT NULL,
  `updated_by` varchar(255) DEFAULT NULL,
  `state_id` bigint NOT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_region_id` (`region_id`),
  CONSTRAINT `fk_region_state` FOREIGN KEY (`state_id`) REFERENCES `states` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `branch` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `branch_id` varchar(255) DEFAULT NULL,
  `branch_name` varchar(255) DEFAULT NULL,
  `created_at` datetime(6) DEFAULT NULL,
  `created_by` varchar(255) DEFAULT NULL,
  `manager_id` varchar(255) DEFAULT NULL,
  `updated_at` datetime(6) DEFAULT NULL,
  `updated_by` varchar(255) DEFAULT NULL,
  `region_id` bigint DEFAULT NULL,
  `loan_type` varchar(10) NOT NULL DEFAULT 'GROUP',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_branch_id` (`branch_id`),
  CONSTRAINT `fk_branch_region` FOREIGN KEY (`region_id`) REFERENCES `region` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `loan_settings` (
  `id` bigint NOT NULL,
  `loan_type` varchar(20) NOT NULL DEFAULT 'business',
  `default_interest_rate` decimal(9,4) NOT NULL,
  `default_interest_basis` varchar(10) NOT NULL,
  `max_loan_amount` decimal(12,2) NOT NULL,
  `processing_fee_percent` decimal(5,2) NOT NULL,
  `penalty_amount` decimal(10,2) NOT NULL,
  `grace_days` int NOT NULL DEFAULT '0',
  `go_live_date` date DEFAULT NULL,
  `penalty_job_start_month` varchar(7) DEFAULT NULL,
  `updated_by` varchar(50) DEFAULT NULL,
  `updated_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uq_ls_loan_type` (`loan_type`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `loan_amount_range` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `loan_type` varchar(20) NOT NULL DEFAULT 'business',
  `from_amount` decimal(12,2) NOT NULL,
  `to_amount` decimal(12,2) NOT NULL,
  `sort_order` int NOT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uq_lar_type_from` (`loan_type`,`from_amount`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `loan_amount_range_tenure` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `range_id` bigint NOT NULL,
  `tenure_months` int NOT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uq_lart` (`range_id`,`tenure_months`),
  CONSTRAINT `fk_lart_range` FOREIGN KEY (`range_id`) REFERENCES `loan_amount_range` (`id`) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `loan_settings_history` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `loan_type` varchar(20) NOT NULL DEFAULT 'business',
  `field_name` varchar(50) NOT NULL,
  `old_value` text,
  `new_value` text,
  `changed_by` varchar(50) NOT NULL,
  `changed_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `users` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `address` varchar(255) DEFAULT NULL,
  `email` varchar(255) NOT NULL,
  `first_name` varchar(255) NOT NULL,
  `last_name` varchar(255) NOT NULL,
  `loan_type` varchar(255) NOT NULL,
  `password` varchar(255) NOT NULL,
  `phone_no` varchar(255) DEFAULT NULL,
  `user_id` varchar(255) DEFAULT NULL,
  `username` varchar(255) NOT NULL,
  PRIMARY KEY (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `roles` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `loan_type` varchar(255) NOT NULL,
  `role_description` varchar(255) DEFAULT NULL,
  `role_name` varchar(255) NOT NULL,
  PRIMARY KEY (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `actions` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `action_description` varchar(255) NOT NULL,
  `action_name` varchar(255) NOT NULL,
  `loan_type` varchar(255) NOT NULL,
  PRIMARY KEY (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `role_action_mapping` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `action_id` bigint NOT NULL,
  `loan_type` varchar(255) NOT NULL,
  `role_id` bigint NOT NULL,
  PRIMARY KEY (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `user_role_mapping` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `loan_type` varchar(255) NOT NULL,
  `role_id` bigint NOT NULL,
  `user_id` varchar(255) NOT NULL,
  PRIMARY KEY (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `user_branch_mapping` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `user_id` varchar(255) NOT NULL,
  `branch_id` bigint NOT NULL,
  `created_by` varchar(50) DEFAULT NULL,
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `customer` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `aadhaar_number` varchar(12) DEFAULT NULL,
  `name` varchar(255) DEFAULT NULL,
  `phone` varchar(15) DEFAULT NULL,
  PRIMARY KEY (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `loan_applications` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `customer_id` bigint NOT NULL,
  `branch_id` bigint NOT NULL,
  `loan_amount` double NOT NULL,
  `current_stage` varchar(255) NOT NULL,
  `stage_status` varchar(255) NOT NULL,
  PRIMARY KEY (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `loan_schedule` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `loan_application_id` bigint NOT NULL,
  `interest_rate` double NOT NULL,
  `disbursed_amount` decimal(38,2) NOT NULL,
  PRIMARY KEY (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `loan_transaction` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `loan_application_id` bigint NOT NULL,
  `paid_amount` decimal(38,2) NOT NULL,
  PRIMARY KEY (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `payment_collection` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `loan_application_id` bigint NOT NULL,
  `paid_amount` decimal(38,2) NOT NULL,
  PRIMARY KEY (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `penalty` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `loan_application_id` bigint NOT NULL,
  `penalty_amount` decimal(38,2) NOT NULL,
  PRIMARY KEY (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `agent_customer_assignments` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `agent_user_id` varchar(255) NOT NULL,
  `loan_application_id` bigint NOT NULL,
  `loan_amount` double DEFAULT NULL,
  PRIMARY KEY (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `nominees` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `nominee_id` varchar(255) DEFAULT NULL,
  `member_id` bigint DEFAULT NULL,
  PRIMARY KEY (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `members` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `member_id` varchar(255) DEFAULT NULL,
  `monthly_income` double DEFAULT NULL,
  `nominee_id` bigint DEFAULT NULL,
  PRIMARY KEY (`id`),
  CONSTRAINT `fk_members_nominee` FOREIGN KEY (`nominee_id`) REFERENCES `nominees` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

ALTER TABLE `nominees` ADD CONSTRAINT `fk_nominees_member` FOREIGN KEY (`member_id`) REFERENCES `members` (`id`);

CREATE TABLE `center` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `center_id` varchar(255) DEFAULT NULL,
  `center_name` varchar(255) NOT NULL,
  `branch_id` bigint DEFAULT NULL,
  PRIMARY KEY (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `center_member_mapping` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `center_id` varchar(255) DEFAULT NULL,
  `member_id` varchar(255) DEFAULT NULL,
  PRIMARY KEY (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `member_loans` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `member_loan_id` varchar(255) DEFAULT NULL,
  `member_id` varchar(255) DEFAULT NULL,
  `center_id` varchar(255) DEFAULT NULL,
  PRIMARY KEY (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `loan_emi` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `emi_id` varchar(255) DEFAULT NULL,
  `member_loan_id` varchar(255) DEFAULT NULL,
  PRIMARY KEY (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `loan_collection` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `member_loan_id` varchar(255) DEFAULT NULL,
  `collected_amount` decimal(38,2) DEFAULT NULL,
  PRIMARY KEY (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `loan_collection_receipt` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `receipt_id` varchar(40) NOT NULL,
  `member_loan_id` varchar(255) NOT NULL,
  PRIMARY KEY (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- Synthetic sample rows
INSERT INTO `states` (`id`, `created_at`, `created_by`, `state_id`, `state_name`) VALUES
  (1, '2026-01-01 00:00:00', '1', 'S01', 'Test State Alpha'),
  (2, '2026-01-01 00:00:00', '1', 'S02', 'Test State Beta');

INSERT INTO `region` (`id`, `created_at`, `created_by`, `region_id`, `region_name`, `state_id`) VALUES
  (1, '2026-01-01 00:00:00', '1', 'R001', 'Test Region North', 1),
  (2, '2026-01-01 00:00:00', '1', 'R002', 'Test Region South', 2);

INSERT INTO `branch` (`id`, `branch_id`, `branch_name`, `region_id`, `loan_type`) VALUES
  (1, 'B001', 'Test Branch Main', 1, 'BUSINESS'),
  (2, 'B002', 'Test Branch Unassigned', NULL, 'BUSINESS'),
  (3, 'B003', 'Test Branch Main', 1, 'BUSINESS'),
  (4, 'B004', 'Test Branch Group', 2, 'GROUP');

INSERT INTO `loan_settings` (`id`, `loan_type`, `default_interest_rate`, `default_interest_basis`, `max_loan_amount`, `processing_fee_percent`, `penalty_amount`, `grace_days`, `go_live_date`, `penalty_job_start_month`, `updated_by`) VALUES
  (1, 'business', 1.7500, 'MONTHLY', 250000.00, 4.50, 600.00, 2, '2026-01-01', '2026-02', '10001');

INSERT INTO `loan_amount_range` (`id`, `loan_type`, `from_amount`, `to_amount`, `sort_order`) VALUES
  (1, 'business', 1.00, 100000.00, 1),
  (2, 'business', 100001.00, 250000.00, 2);

INSERT INTO `loan_amount_range_tenure` (`id`, `range_id`, `tenure_months`) VALUES
  (1, 1, 12),
  (2, 2, 12),
  (3, 2, 15),
  (4, 2, 18);

INSERT INTO `loan_settings_history` (`id`, `loan_type`, `field_name`, `old_value`, `new_value`, `changed_by`) VALUES
  (1, 'business', 'penalty_amount', '500.00', '600.00', '10001');

INSERT INTO `members` (`id`, `member_id`, `monthly_income`, `nominee_id`) VALUES
  (1, 'M001', 15000.0, NULL);
INSERT INTO `nominees` (`id`, `nominee_id`, `member_id`) VALUES
  (1, 'N001', 1);
UPDATE `members` SET `nominee_id` = 1 WHERE `id` = 1;
