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
  `gender` varchar(20) DEFAULT NULL,
  `marital_status` varchar(30) DEFAULT NULL,
  `dob` date DEFAULT NULL,
  `phone` varchar(15) DEFAULT NULL,
  `email` varchar(255) DEFAULT NULL,
  `pan_number` varchar(10) DEFAULT NULL,
  `address` varchar(500) DEFAULT NULL,
  `district` varchar(100) DEFAULT NULL,
  `state` varchar(100) DEFAULT NULL,
  `pincode` varchar(10) DEFAULT NULL,
  `business_name` varchar(255) DEFAULT NULL,
  `business_type` varchar(100) DEFAULT NULL,
  `needs_review` tinyint(1) NOT NULL DEFAULT '0',
  `source_application_id` bigint DEFAULT NULL,
  PRIMARY KEY (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `loan_applications` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `customer_id` bigint NOT NULL,
  `branch_id` bigint NOT NULL,
  `loan_amount` double NOT NULL,
  `existing_loan_amount` double DEFAULT NULL,
  `loan_purpose` varchar(255) DEFAULT NULL,
  `business_address` varchar(255) DEFAULT NULL,
  `current_stage` varchar(255) NOT NULL,
  `stage_status` varchar(255) NOT NULL,
  `submission_date` date NOT NULL DEFAULT '2026-01-01',
  `rejection_reason` text,
  `interest_basis` varchar(10) DEFAULT NULL,
  `interest_rate` decimal(9,4) DEFAULT NULL,
  `tenure_months` int DEFAULT NULL,
  `rate_set_by` varchar(50) DEFAULT NULL,
  `created_by_user_id` varchar(50) DEFAULT NULL,
  PRIMARY KEY (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `guarantors` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `aadhar` varchar(255) DEFAULT NULL,
  `business` varchar(255) DEFAULT NULL,
  `name` varchar(255) DEFAULT NULL,
  `phone` varchar(255) DEFAULT NULL,
  `relation` varchar(255) DEFAULT NULL,
  `loan_application_id` bigint DEFAULT NULL,
  PRIMARY KEY (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `televerification_records` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `loan_application_id` bigint NOT NULL,
  `applicant_overall_status` varchar(255) DEFAULT NULL,
  `applicant_overall_remarks` text,
  `guarantor1_overall_status` varchar(255) DEFAULT NULL,
  `guarantor1_overall_remarks` text,
  `guarantor2_overall_status` varchar(255) DEFAULT NULL,
  `guarantor2_overall_remarks` text,
  `verification_date` date DEFAULT NULL,
  PRIMARY KEY (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `shop_verification_records` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `loan_application_id` bigint NOT NULL,
  `address_verified` bit(1) DEFAULT NULL,
  `shop_address_verified` bit(1) DEFAULT NULL,
  `business_activity_verified` bit(1) DEFAULT NULL,
  `shop_existence_verified` bit(1) DEFAULT NULL,
  `overall_status` varchar(255) DEFAULT NULL,
  `remarks` text,
  `verification_date` date DEFAULT NULL,
  PRIMARY KEY (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `processing_fee_records` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `loan_application_id` bigint NOT NULL,
  `amount_paid` double NOT NULL,
  `fee_percent` decimal(5,2) DEFAULT NULL,
  `calculated_fee` decimal(12,2) DEFAULT NULL,
  PRIMARY KEY (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `disbursement_records` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `agent_id` bigint DEFAULT NULL,
  `disbursed_amount` double NOT NULL,
  `disbursement_date` date NOT NULL,
  `loan_application_id` bigint NOT NULL,
  `payment_method` varchar(255) DEFAULT NULL,
  `transaction_reference` varchar(255) DEFAULT NULL,
  `collection_agent_user_id` varchar(255) DEFAULT NULL,
  PRIMARY KEY (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `loan_schedule` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `loan_application_id` bigint NOT NULL,
  `interest_rate` double NOT NULL,
  `interest_rate_input` decimal(9,4) DEFAULT NULL,
  `interest_basis` varchar(10) DEFAULT NULL,
  `disbursed_amount` decimal(38,2) NOT NULL,
  `disbursed_date` date NOT NULL DEFAULT '2026-01-01',
  `interest_amount` decimal(38,2) NOT NULL DEFAULT 0.00,
  `total_amount` decimal(38,2) NOT NULL DEFAULT 0.00,
  `total_paid_amount` decimal(38,2) NOT NULL DEFAULT 0.00,
  `total_outstanding_amount` decimal(38,2) NOT NULL DEFAULT 0.00,
  `penalty_amount` decimal(38,2) NOT NULL DEFAULT 0.00,
  `tenure` int NOT NULL DEFAULT 3,
  `status` varchar(30) NOT NULL DEFAULT 'ACTIVE',
  `loan_start_date` date NOT NULL DEFAULT '2026-01-02',
  `loan_end_date` date NOT NULL DEFAULT '2026-04-01',
  PRIMARY KEY (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `loan_transaction` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `create_date` datetime(6) DEFAULT NULL,
  `update_date` datetime(6) DEFAULT NULL,
  `loan_application_id` bigint NOT NULL,
  `paid_amount` decimal(38,2) NOT NULL,
  `transaction_type` varchar(40) NOT NULL DEFAULT 'PAYMENT_ADDED',
  `payment_method` varchar(30) DEFAULT 'CASH',
  `reference_number` varchar(50) DEFAULT NULL,
  `collected_by_user_id` varchar(50) DEFAULT NULL,
  `allocated_agent_user_id` varchar(255) DEFAULT NULL,
  `emi_only` tinyint(1) NOT NULL DEFAULT '0',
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
  `create_date` datetime(6) DEFAULT NULL,
  `update_date` datetime(6) DEFAULT NULL,
  `update_by` bigint DEFAULT NULL,
  `loan_application_id` bigint NOT NULL,
  `penalty_amount` decimal(38,2) NOT NULL,
  `paid_amount` decimal(38,2) DEFAULT 0.00,
  `penalty_period` varchar(7) DEFAULT NULL,
  `status` varchar(20) NOT NULL DEFAULT 'ADDED',
  `reason` varchar(255) DEFAULT NULL,
  PRIMARY KEY (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `agent_customer_assignments` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `agent_user_id` varchar(255) NOT NULL,
  `loan_application_id` bigint NOT NULL,
  `loan_amount` double DEFAULT NULL,
  `allocation_type` varchar(10) NOT NULL DEFAULT 'PERMANENT',
  `valid_from` date NOT NULL DEFAULT '2026-01-01',
  `valid_to` date DEFAULT NULL,
  `ended_at` datetime DEFAULT NULL,
  `assigned_by` varchar(50) DEFAULT '10003',
  `ended_by` varchar(50) DEFAULT NULL,
  `end_reason` varchar(50) DEFAULT NULL,
  PRIMARY KEY (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `nominees` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `nominee_id` varchar(255) DEFAULT NULL,
  `member_id` bigint DEFAULT NULL,
  `nominee_first_name` varchar(80) DEFAULT NULL,
  `nominee_middle_name` varchar(80) DEFAULT NULL,
  `nominee_last_name` varchar(80) DEFAULT NULL,
  `nominee_relation` varchar(60) DEFAULT NULL,
  `nominee_father_name` varchar(150) DEFAULT NULL,
  `nominee_mother_name` varchar(150) DEFAULT NULL,
  `nominee_spouse_name` varchar(150) DEFAULT NULL,
  `nominee_dob` date DEFAULT NULL,
  `nominee_gender` varchar(20) DEFAULT NULL,
  `nominee_marital_status` varchar(20) DEFAULT NULL,
  `nominee_occupation_details` varchar(255) DEFAULT NULL,
  `nominee_phone` varchar(20) DEFAULT NULL,
  `nominee_adhaar` varchar(20) DEFAULT NULL,
  `nominee_pan` varchar(20) DEFAULT NULL,
  `nominee_address_line1` varchar(250) DEFAULT NULL,
  `nominee_address_line2` varchar(250) DEFAULT NULL,
  `nominee_pincode` varchar(10) DEFAULT NULL,
  PRIMARY KEY (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `members` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `member_id` varchar(255) DEFAULT NULL,
  `first_name` varchar(100) DEFAULT NULL,
  `middle_name` varchar(100) DEFAULT NULL,
  `last_name` varchar(100) DEFAULT NULL,
  `father_name` varchar(150) DEFAULT NULL,
  `mother_name` varchar(150) DEFAULT NULL,
  `husband_name` varchar(150) DEFAULT NULL,
  `dob` date DEFAULT NULL,
  `gender` varchar(20) DEFAULT NULL,
  `marital_status` varchar(20) DEFAULT NULL,
  `religion` varchar(40) DEFAULT NULL,
  `category` varchar(40) DEFAULT NULL,
  `subcaste` varchar(80) DEFAULT NULL,
  `phone_no` varchar(20) DEFAULT NULL,
  `aadhaar_card_number` varchar(20) DEFAULT NULL,
  `pan_card_number` varchar(20) DEFAULT NULL,
  `house_type` varchar(40) DEFAULT NULL,
  `present_address_line1` varchar(250) DEFAULT NULL,
  `present_address_line2` varchar(250) DEFAULT NULL,
  `present_pincode` varchar(10) DEFAULT NULL,
  `permanent_address_line1` varchar(250) DEFAULT NULL,
  `permanent_address_line2` varchar(250) DEFAULT NULL,
  `permanent_pincode` varchar(10) DEFAULT NULL,
  `years_in_present_location` int DEFAULT NULL,
  `monthly_income` double DEFAULT NULL,
  `occupation_details` varchar(255) DEFAULT NULL,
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
  `collection_day` varchar(30) DEFAULT NULL,
  `collection_time` varchar(20) DEFAULT NULL,
  `agent_id` varchar(50) DEFAULT NULL,
  `center_size` int DEFAULT NULL,
  `status` varchar(20) DEFAULT NULL,
  `created_at` datetime DEFAULT NULL,
  PRIMARY KEY (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `center_member_mapping` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `center_id` varchar(255) DEFAULT NULL,
  `member_id` varchar(255) DEFAULT NULL,
  `is_leader` bit(1) DEFAULT b'0',
  `status` varchar(20) DEFAULT 'ACTIVE',
  `updated_at` datetime DEFAULT NULL,
  PRIMARY KEY (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `center_size_request` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `center_id` varchar(255) NOT NULL,
  `requested_value` varchar(50) DEFAULT NULL,
  `reason` varchar(500) DEFAULT NULL,
  `status` varchar(20) NOT NULL DEFAULT 'PENDING',
  `created_by` varchar(50) DEFAULT NULL,
  `created_at` datetime DEFAULT NULL,
  `updated_by` varchar(50) DEFAULT NULL,
  `updated_at` datetime DEFAULT NULL,
  `rejection_reason` varchar(500) DEFAULT NULL,
  PRIMARY KEY (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `member_loans` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `member_loan_id` varchar(255) DEFAULT NULL,
  `member_id` varchar(255) DEFAULT NULL,
  `center_id` varchar(255) DEFAULT NULL,
  `loan_amount` decimal(38,2) DEFAULT NULL,
  `interest_rate` decimal(10,4) DEFAULT NULL,
  `interest_basis` varchar(20) DEFAULT NULL,
  `tenure_months` int DEFAULT NULL,
  `interest_amount` decimal(38,2) DEFAULT NULL,
  `total_payable_amount` decimal(38,2) DEFAULT NULL,
  `emi_frequency` varchar(20) DEFAULT NULL,
  `miscellenous_fee` decimal(38,2) DEFAULT NULL,
  `loan_purpose` varchar(255) DEFAULT NULL,
  `stage` varchar(50) DEFAULT NULL,
  `status` varchar(30) DEFAULT NULL,
  `applied_date` date DEFAULT NULL,
  `rejection_reason` varchar(500) DEFAULT NULL,
  PRIMARY KEY (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `loan_televerification` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `member_loan_id` varchar(255) DEFAULT NULL,
  `call_date` date DEFAULT NULL,
  `called_by` varchar(50) DEFAULT NULL,
  `call_status` varchar(30) DEFAULT NULL,
  `result` varchar(30) DEFAULT NULL,
  `reschedule_date` date DEFAULT NULL,
  `remarks` varchar(500) DEFAULT NULL,
  PRIMARY KEY (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `loan_processing_fee` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `member_loan_id` varchar(255) DEFAULT NULL,
  `processing_fee` decimal(9,4) DEFAULT NULL,
  `fee_amount` decimal(38,2) DEFAULT NULL,
  `fee_amount_received` decimal(38,2) DEFAULT NULL,
  `payment_mode` varchar(30) DEFAULT NULL,
  `payment_reference` varchar(80) DEFAULT NULL,
  `payment_status` varchar(20) DEFAULT NULL,
  `paid_date` date DEFAULT NULL,
  `collected_by` varchar(50) DEFAULT NULL,
  `remarks` varchar(500) DEFAULT NULL,
  PRIMARY KEY (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `loan_disbursement` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `member_loan_id` varchar(255) DEFAULT NULL,
  `disbursed_amount` decimal(38,2) DEFAULT NULL,
  `disbursed_date` date DEFAULT NULL,
  `payment_mode` varchar(30) DEFAULT NULL,
  `reference_number` varchar(80) DEFAULT NULL,
  `disbursed_by` varchar(50) DEFAULT NULL,
  `remarks` varchar(500) DEFAULT NULL,
  PRIMARY KEY (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `loan_emi` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `emi_id` varchar(255) DEFAULT NULL,
  `member_loan_id` varchar(255) DEFAULT NULL,
  `installment_no` int DEFAULT NULL,
  `due_date` date DEFAULT NULL,
  `emi_amount` decimal(38,2) DEFAULT NULL,
  `paid_amount` decimal(38,2) DEFAULT NULL,
  PRIMARY KEY (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `loan_penalty` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `member_loan_id` varchar(255) DEFAULT NULL,
  `emi_id` varchar(255) DEFAULT NULL,
  `penalty_amount` decimal(38,2) DEFAULT NULL,
  `paid_amount` decimal(38,2) DEFAULT NULL,
  `penalty_status` varchar(30) DEFAULT NULL,
  `calculated_date` date DEFAULT NULL,
  `waived_at` datetime DEFAULT NULL,
  `waived_by` varchar(50) DEFAULT NULL,
  `waive_reason` varchar(500) DEFAULT NULL,
  PRIMARY KEY (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `loan_collection` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `member_loan_id` varchar(255) DEFAULT NULL,
  `receipt_id` varchar(40) DEFAULT NULL,
  `collected_amount` decimal(38,2) DEFAULT NULL,
  `collection_date` date DEFAULT NULL,
  `payment_mode` varchar(30) DEFAULT NULL,
  `collected_by` varchar(50) DEFAULT NULL,
  PRIMARY KEY (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `loan_collection_receipt` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `receipt_id` varchar(40) NOT NULL,
  `member_loan_id` varchar(255) NOT NULL,
  `total_amount` decimal(38,2) DEFAULT NULL,
  `emi_applied_amount` decimal(38,2) DEFAULT NULL,
  `penalty_applied_amount` decimal(38,2) DEFAULT NULL,
  `payment_mode` varchar(30) DEFAULT NULL,
  `reference_number` varchar(80) DEFAULT NULL,
  `collected_by` varchar(50) DEFAULT NULL,
  `collection_date` date DEFAULT NULL,
  `emi_only` bit(1) DEFAULT b'0',
  PRIMARY KEY (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `loan_foreclosure` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `member_loan_id` varchar(255) NOT NULL,
  `outstanding_amount` decimal(38,2) DEFAULT NULL,
  `penalty_amount` decimal(38,2) DEFAULT NULL,
  `penalty_waived_amount` decimal(38,2) DEFAULT NULL,
  `rebate_amount` decimal(38,2) DEFAULT NULL,
  `settlement_amount` decimal(38,2) DEFAULT NULL,
  `settlement_date` date DEFAULT NULL,
  `payment_mode` varchar(30) DEFAULT NULL,
  `reference_number` varchar(80) DEFAULT NULL,
  `approved_by` varchar(50) DEFAULT NULL,
  `remarks` varchar(500) DEFAULT NULL,
  PRIMARY KEY (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `loan_files` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `loan_application_id` bigint NOT NULL,
  `file_type` varchar(60) NOT NULL,
  `file_url` varchar(1000) NOT NULL,
  `file_name` varchar(255) DEFAULT NULL,
  `uploaded_at` datetime DEFAULT NULL,
  PRIMARY KEY (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `shop_verification_files` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `loan_application_id` bigint NOT NULL,
  `file_type` varchar(60) NOT NULL,
  `file_url` varchar(1000) NOT NULL,
  `file_name` varchar(255) DEFAULT NULL,
  `uploaded_at` datetime DEFAULT NULL,
  PRIMARY KEY (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `disbursement_files` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `loan_application_id` bigint NOT NULL,
  `file_type` varchar(60) NOT NULL,
  `file_url` varchar(1000) NOT NULL,
  `file_name` varchar(255) DEFAULT NULL,
  `uploaded_at` datetime DEFAULT NULL,
  PRIMARY KEY (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `member_files` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `member_id` varchar(255) NOT NULL,
  `file_type` varchar(60) NOT NULL,
  `file_url` varchar(1000) NOT NULL,
  `file_name` varchar(255) DEFAULT NULL,
  `uploaded_at` datetime DEFAULT NULL,
  PRIMARY KEY (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `nominee_files` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `nominee_id` bigint NOT NULL,
  `file_type` varchar(60) NOT NULL,
  `file_url` varchar(1000) NOT NULL,
  `file_name` varchar(255) DEFAULT NULL,
  `uploaded_at` datetime DEFAULT NULL,
  PRIMARY KEY (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- Columns as be-gl model/groupLoans/LoanDocument.java maps them (no owner column; the owner follows from the type)
CREATE TABLE `loan_documents` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `loan_document_id` varchar(255) DEFAULT NULL,
  `member_loan_id` varchar(255) DEFAULT NULL,
  `document_type` varchar(60) DEFAULT NULL,
  `document_url` varchar(1000) DEFAULT NULL,
  `verification_status` varchar(255) DEFAULT NULL,
  `verified_by` varchar(255) DEFAULT NULL,
  `remarks` varchar(255) DEFAULT NULL,
  `uploaded_at` datetime(6) DEFAULT NULL,
  `verified_at` datetime(6) DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_loan_documents_doc_id` (`loan_document_id`)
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
  (1, 'business', 1.7500, 'MONTHLY', 250000.00, 4.50, 600.00, 2, '2026-01-01', '2026-02', '10001'),
  (2, 'group', 2.0000, 'MONTHLY', 50000.00, 2.00, 50.00, 0, '2026-01-01', '2026-02', '10001');

INSERT INTO `loan_amount_range` (`id`, `loan_type`, `from_amount`, `to_amount`, `sort_order`) VALUES
  (1, 'business', 1.00, 100000.00, 1),
  (2, 'business', 100001.00, 250000.00, 2),
  (3, 'group', 1.00, 50000.00, 1);

INSERT INTO `loan_amount_range_tenure` (`id`, `range_id`, `tenure_months`) VALUES
  (1, 1, 12),
  (2, 2, 12),
  (3, 2, 15),
  (4, 2, 18),
  (5, 3, 12);

INSERT INTO `loan_settings_history` (`id`, `loan_type`, `field_name`, `old_value`, `new_value`, `changed_by`) VALUES
  (1, 'business', 'penalty_amount', '500.00', '600.00', '10001');

-- Synthetic group centres, members, nominees, memberships, and size requests (T-14 N1-N3, zero real PII)
INSERT INTO `center` (`id`, `center_id`, `center_name`, `branch_id`, `collection_day`, `collection_time`, `agent_id`, `center_size`, `status`, `created_at`) VALUES
  (1, 'C001', 'Synthetic Centre Alpha', 4, 'Monday', '09:30 AM', '10002', 10, 'active', '2026-01-01 09:00:00'),
  (2, 'C002', 'Synthetic Centre No Agent', 4, 'WED', '10:00', NULL, NULL, NULL, '2026-01-02 09:00:00'),
  (3, 'C003', 'Synthetic Centre Bad Day', 4, 'FUNDAY', '10:00', '10002', 10, 'active', '2026-01-03 09:00:00'),
  (4, 'C004', 'Synthetic Centre Over Size', 4, 'FRI', '11:00', '10002', 1, 'mystery', '2026-01-04 09:00:00');

INSERT INTO `members` (
  `id`, `member_id`, `first_name`, `middle_name`, `last_name`, `father_name`, `mother_name`, `husband_name`,
  `dob`, `gender`, `marital_status`, `religion`, `category`, `subcaste`,
  `phone_no`, `aadhaar_card_number`, `pan_card_number`, `house_type`,
  `present_address_line1`, `present_address_line2`, `present_pincode`,
  `permanent_address_line1`, `permanent_address_line2`, `permanent_pincode`,
  `years_in_present_location`, `monthly_income`, `occupation_details`, `nominee_id`
) VALUES
  (1, 'M001', 'Synthetic', 'Devi', 'MemberOne', 'Syn Father', 'Syn Mother', 'Syn Spouse',
   '1991-01-10', 'FEMALE', 'MARRIED', 'REL_SYN', 'GEN', 'SUB_SYN',
   '9876600001', '777700001111', 'FGHIJ5678K', 'OWNED',
   '11 Syn Lane', 'Ward 2', '560011',
   '12 Syn Village', 'Taluk Syn', '560012',
   5, 15000.1250, 'Tailoring', NULL),
  (2, 'M002', 'Synthetic', NULL, 'BadAadhaar', NULL, NULL, NULL,
   '1992-02-11', 'FEMALE', 'MARRIED', NULL, NULL, NULL,
   '9876600002', 'bad-123', NULL, NULL,
   NULL, NULL, NULL,
   NULL, NULL, NULL,
   NULL, 12000.0, NULL, NULL),
  (3, 'M003', 'Synthetic', NULL, 'DupAadhaar', NULL, NULL, NULL,
   '1993-03-12', 'FEMALE', 'SINGLE', NULL, NULL, NULL,
   '9876600003', '777700001111', NULL, NULL,
   NULL, NULL, NULL,
   NULL, NULL, NULL,
   NULL, 11000.0, NULL, NULL),
  (4, 'M004', 'Synthetic', NULL, 'NoCentre', NULL, NULL, NULL,
   '1994-04-13', 'FEMALE', 'MARRIED', NULL, NULL, NULL,
   '9876600004', '777700004444', NULL, NULL,
   NULL, NULL, NULL,
   NULL, NULL, NULL,
   NULL, 10000.0, NULL, NULL),
  (5, 'M005', 'Synthetic', NULL, 'DoubleActive', NULL, NULL, NULL,
   '1995-05-14', 'FEMALE', 'MARRIED', NULL, NULL, NULL,
   '9876600005', '777700005555', NULL, NULL,
   NULL, NULL, NULL,
   NULL, NULL, NULL,
   NULL, 13000.0, NULL, NULL),
  (6, 'M006', 'Synthetic', NULL, 'OverSizeOne', NULL, NULL, NULL,
   '1996-06-15', 'FEMALE', 'MARRIED', NULL, NULL, NULL,
   '9876600006', '777700006666', NULL, NULL,
   NULL, NULL, NULL,
   NULL, NULL, NULL,
   NULL, 14000.0, NULL, NULL),
  (7, 'M007', 'Synthetic', NULL, 'OverSizeTwo', NULL, NULL, NULL,
   '1997-07-16', 'FEMALE', 'SINGLE', NULL, NULL, NULL,
   '9876600007', '777700007777', NULL, NULL,
   NULL, NULL, NULL,
   NULL, NULL, NULL,
   NULL, 14500.0, NULL, NULL),
  (8, 'M008', 'Synthetic', NULL, 'BadPhone', NULL, NULL, NULL,
   '1998-08-17', 'FEMALE', 'MARRIED', NULL, NULL, NULL,
   'not-a-phone', '777700008888', NULL, NULL,
   NULL, NULL, NULL,
   NULL, NULL, NULL,
   NULL, 12500.0, NULL, NULL),
  (9, 'M009', 'Synthetic', NULL, 'SkippedCentre', NULL, NULL, NULL,
   '1999-09-18', 'FEMALE', 'SINGLE', NULL, NULL, NULL,
   '9876600009', '777700009999', NULL, NULL,
   NULL, NULL, NULL,
   NULL, NULL, NULL,
   NULL, 11500.0, NULL, NULL);

INSERT INTO `nominees` (
  `id`, `nominee_id`, `member_id`, `nominee_first_name`, `nominee_middle_name`, `nominee_last_name`,
  `nominee_relation`, `nominee_phone`, `nominee_adhaar`, `nominee_pincode`
) VALUES
  (1, 'N001', 1, 'Synthetic', 'Kumar', 'NomineeOne', 'SPOUSE', '9876610001', '777799990001', '560011'),
  (2, 'N002', 2, 'Synthetic', NULL, 'NomineeTwo', 'Uncle', '9876610002', '777799990002', '560012'),
  (3, 'N003', 3, 'Synthetic', NULL, 'NomineeSkipped', 'BROTHER', '9876610003', '777799990003', '560013'),
  (4, 'N004', 1, 'Synthetic', NULL, 'NomineeDupMember', 'SISTER', '9876610004', '777799990004', '560014');
UPDATE `members` SET `nominee_id` = 1 WHERE `id` = 1;
UPDATE `members` SET `nominee_id` = 2 WHERE `id` = 2;
UPDATE `members` SET `nominee_id` = 3 WHERE `id` = 3;

INSERT INTO `center_member_mapping` (`id`, `center_id`, `member_id`, `is_leader`, `status`, `updated_at`) VALUES
  (1, 'C001', 'M001', b'1', 'ACTIVE', '2026-01-05 10:00:00'),
  (2, 'C001', 'M002', b'0', 'ACTIVE', NULL),
  (3, 'C001', 'M003', b'0', 'ACTIVE', '2026-01-07 10:00:00'),
  (4, 'C001', 'M005', b'0', 'ACTIVE', '2026-01-08 10:00:00'),
  (5, 'C002', 'M005', b'0', 'ACTIVE', '2026-01-09 10:00:00'),
  (6, 'C003', 'M001', b'0', 'ACTIVE', '2026-01-10 10:00:00'),
  (7, 'C004', 'M006', b'0', 'ACTIVE', '2026-01-11 10:00:00'),
  (8, 'C004', 'M007', b'0', 'ACTIVE', '2026-01-11 10:00:00'),
  (9, 'C001', 'M008', b'0', 'ACTIVE', '2026-01-12 10:00:00'),
  (10, 'C003', 'M009', b'0', 'ACTIVE', '2026-01-13 10:00:00');

INSERT INTO `center_size_request` (`id`, `center_id`, `requested_value`, `reason`, `status`, `created_by`, `created_at`, `updated_by`, `updated_at`, `rejection_reason`) VALUES
  (1, 'C001', '15', 'Demand growth synthetic', 'APPROVED', '10002', '2026-01-10 10:00:00', '10003', '2026-01-11 10:00:00', 'Approved synthetic'),
  (2, 'C001', 'not-a-number', 'Bad value synthetic', 'PENDING', '99999', '2026-01-12 10:00:00', NULL, NULL, NULL),
  (3, 'C001', '18', 'Unmapped user synthetic', 'PENDING', '99999', '2026-01-13 10:00:00', NULL, NULL, NULL),
  (4, 'C002', '12', 'Default current size test', 'PENDING', '10002', '2026-01-14 10:00:00', NULL, NULL, NULL);

-- Synthetic group loan applications and loans for T-14 N4 and 05-compare (zero real PII)
INSERT INTO `member_loans` (
  `id`, `member_loan_id`, `member_id`, `center_id`, `loan_amount`, `interest_rate`, `interest_basis`,
  `tenure_months`, `interest_amount`, `total_payable_amount`, `emi_frequency`, `miscellenous_fee`,
  `loan_purpose`, `stage`, `status`, `applied_date`, `rejection_reason`
) VALUES
  (1, 'ML-SYN-001', 'M001', 'C001', 10000.00, 2.0000, 'MONTHLY', 3, 600.00, 10600.00, 'WEEKLY', 0.00, 'GroupAppliedSyn', 'UNKNOWN_GROUP_STAGE', 'APPLIED', '2026-01-05', NULL),
  (2, 'ML-SYN-002', 'M002', 'C001', 10000.00, 2.0000, 'MONTHLY', 3, 600.00, 10600.00, 'WEEKLY', 0.00, 'GroupRejectedSyn', 'TELE_PENDING', 'REJECTED', '2026-01-06', 'RejectedGroupSyn'),
  (3, 'ML-SYN-003', 'M006', 'C004', 10000.00, 2.0000, 'MONTHLY', 3, 600.00, 10600.00, 'MONTHLY', 50.00, 'GroupMonthlyActiveSyn', 'DISBURSED', 'ACTIVE', '2026-01-01', NULL),
  (4, 'ML-SYN-004', 'M007', 'C004', 10000.00, 2.0000, 'MONTHLY', 3, 600.00, 10600.00, 'MONTHLY', 0.00, 'GroupMonthlyClosedSyn', 'DISBURSED', 'COMPLETED', '2026-01-01', NULL),
  (5, 'ML-SYN-005', 'M006', 'C004', 10000.00, 2.0000, NULL, 3, 1500.00, 11500.00, 'MONTHLY', 0.00, 'GroupBadOneTimeSyn', 'DISBURSED', 'ACTIVE', '2026-01-01', NULL);

INSERT INTO `loan_televerification` (`id`, `member_loan_id`, `call_date`, `called_by`, `call_status`, `result`, `remarks`) VALUES
  (1, 'ML-SYN-003', '2026-01-01', '10002', 'SUCCESS', 'VERIFIED', 'Syn group call ok');

INSERT INTO `loan_processing_fee` (`id`, `member_loan_id`, `processing_fee`, `fee_amount`, `fee_amount_received`, `payment_mode`, `payment_status`, `paid_date`, `collected_by`) VALUES
  (1, 'ML-SYN-003', 2.0000, 200.00, 200.00, 'CASH', 'PAID', '2026-01-01', '10002');

INSERT INTO `loan_disbursement` (`id`, `member_loan_id`, `disbursed_amount`, `disbursed_date`, `payment_mode`, `reference_number`, `disbursed_by`) VALUES
  (1, 'ML-SYN-003', 10000.00, '2026-01-01', 'BANK_TRANSFER', 'GDISB-SYN-3', '10002'),
  (2, 'ML-SYN-004', 10000.00, '2026-01-01', 'CASH', NULL, '10002'),
  (3, 'ML-SYN-005', 10000.00, '2026-01-01', 'CASH', NULL, '10002');

INSERT INTO `loan_emi` (`id`, `emi_id`, `member_loan_id`, `installment_no`, `due_date`, `emi_amount`, `paid_amount`) VALUES
  (1, 'E-3-1', 'ML-SYN-003', 1, '2026-02-01', 3533.33, 500.00),
  (2, 'E-3-2', 'ML-SYN-003', 2, '2026-03-01', 3533.33, 0.00),
  (3, 'E-3-3', 'ML-SYN-003', 3, '2026-04-01', 3533.34, 0.00),
  (4, 'E-4-1', 'ML-SYN-004', 1, '2026-02-01', 3533.33, 3533.33),
  (5, 'E-4-2', 'ML-SYN-004', 2, '2026-03-01', 3533.33, 3533.33),
  (6, 'E-4-3', 'ML-SYN-004', 3, '2026-04-01', 3533.34, 3533.34),
  (7, 'E-5-1', 'ML-SYN-005', 1, '2026-02-01', 3833.33, 0.00);

INSERT INTO `loan_collection_receipt` (`id`, `receipt_id`, `member_loan_id`, `total_amount`, `emi_applied_amount`, `penalty_applied_amount`, `payment_mode`, `reference_number`, `collected_by`, `collection_date`, `emi_only`) VALUES
  (1, 'RCP-SYN-301', 'ML-SYN-003', 500.00, 500.00, 0.00, 'UPI', 'GUTR-SYN-301', '10002', '2026-01-15', b'0'),
  (2, 'RCP-SYN-401', 'ML-SYN-004', 10600.00, 10600.00, 0.00, 'CASH', NULL, '10002', '2026-02-10', b'0');

-- T-14 §10: a loan_collection row with no receipt is replayed as one payment (GCOL-1)
INSERT INTO `loan_collection` (`id`, `member_loan_id`, `receipt_id`, `collected_amount`, `collection_date`, `payment_mode`, `collected_by`) VALUES
  (1, 'ML-SYN-003', NULL, 200.00, '2026-01-20', 'CASH', '10002');

-- Synthetic RBAC, users, applications, and customers for T-46 full masters & people tests (zero real PII)
INSERT INTO `roles` (`id`, `loan_type`, `role_description`, `role_name`) VALUES
  (1, 'both', 'System admin', 'ADMIN'),
  (2, 'business', 'Business field agent', 'Field Agent'),
  (3, 'group', 'Group field agent', 'Group Agent'),
  (4, 'business', 'Branch operations manager', 'Branch Manager');

INSERT INTO `actions` (`id`, `action_description`, `action_name`, `loan_type`) VALUES
  (1, 'Dashboard', 'dashboard', 'business'),
  (2, 'Collections', 'collections', 'business'),
  (3, 'Loan Settings', 'loan-settings', 'business'),
  (4, 'Group Collections', 'member-loan-collection', 'group'),
  (5, 'Future Unmapped', 'future-unmapped-screen', 'business'),
  (6, 'Locations Screen', 'state-management', 'both');

INSERT INTO `role_action_mapping` (`id`, `action_id`, `loan_type`, `role_id`) VALUES
  (1, 1, 'business', 2),
  (2, 2, 'business', 2),
  (3, 5, 'business', 2),
  (4, 4, 'group', 3),
  (5, 3, 'business', 4),
  (6, 6, 'business', 4),
  (7, 2, 'business', 4);

INSERT INTO `users` (`id`, `email`, `first_name`, `last_name`, `loan_type`, `password`, `phone_no`, `user_id`, `username`) VALUES
  (1, 'staff1@example.test', 'Asha', 'Synthetic', 'business', 'legacy-bcrypt-ignored', '+91 9876543210', '10001', 'asha.bl'),
  (2, 'STAFF1@example.test', 'Asha', 'Synthetic', 'group', 'legacy-bcrypt-ignored', '9876543210', '10002', 'asha.gl'),
  (3, 'mgr@example.test', 'Babu', 'Manager', 'business', 'legacy-bcrypt-ignored', '9876543211', '10003', 'babu.mgr'),
  (4, 'clash@example.test', 'Clash', 'One', 'business', 'legacy-bcrypt-ignored', '9876543212', '10004', 'clash.one'),
  (5, 'clash@example.test', 'Clash', 'Two', 'group', 'legacy-bcrypt-ignored', '9876543299', '10005', 'clash.two'),
  (6, '', 'Nokey', 'Synthetic', 'business', 'legacy-bcrypt-ignored', NULL, '10006', 'nokey.staff');

INSERT INTO `user_role_mapping` (`id`, `loan_type`, `role_id`, `user_id`) VALUES
  (1, 'business', 2, '10001'),
  (2, 'group', 3, '10002'),
  (3, 'business', 4, '10003'),
  (4, 'business', 2, '10004'),
  (5, 'group', 3, '10005'),
  (6, 'business', 4, '10006');

INSERT INTO `user_branch_mapping` (`id`, `user_id`, `branch_id`, `created_by`) VALUES
  (1, '10001', 1, '1'),
  (2, '10002', 4, '1'),
  (3, '10003', 1, '1');

INSERT INTO `loan_applications` (`id`, `customer_id`, `branch_id`, `loan_amount`, `current_stage`, `stage_status`, `submission_date`, `interest_basis`, `interest_rate`, `tenure_months`, `loan_purpose`, `business_address`) VALUES
  (1, 1, 1, 10000.0, 'DISBURSED', 'DONE', '2026-01-01', 'MONTHLY', 2.0000, 3, 'Shop expansion', '10 Synthetic Road'),
  (2, 2, 1, 25000.0, 'APPLY', 'PENDING', '2026-01-05', 'MONTHLY', 2.0000, 3, 'Inventory', '20 Synthetic Road'),
  (3, 3, 1, 30000.0, 'APPLY', 'PENDING', '2026-01-06', 'MONTHLY', 2.0000, 3, 'Equipment', '30 Synthetic Road'),
  (4, 1, 1, 10000.0, 'DISBURSED', 'DONE', '2026-01-01', 'MONTHLY', 2.0000, 3, 'Closed loan test', '10 Synthetic Road'),
  (5, 1, 1, 10000.0, 'DISBURSED', 'DONE', '2026-01-01', 'MONTHLY', 2.0000, 3, 'Overpay quarantine test', '10 Synthetic Road'),
  (6, 1, 1, 10000.0, 'DISBURSED', 'DONE', '2026-01-01', 'MONTHLY', 2.0000, 3, 'Zero-receipt compare test', '10 Synthetic Road'),
  (7, 5, 1, 15000.0, 'APPLY', 'PENDING', '2026-01-07', 'MONTHLY', 2.0000, 3, 'Duplicate PAN test', '50 Synthetic Road'),
  (8, 6, 1, 15000.0, 'APPLY', 'PENDING', '2026-01-08', 'MONTHLY', 2.0000, 3, 'Malformed Aadhaar test', '60 Synthetic Road');

INSERT INTO `guarantors` (`id`, `aadhar`, `business`, `name`, `phone`, `relation`, `loan_application_id`) VALUES
  (1, '888877776666', 'Grocery', 'Synthetic Guarantor One', '9876511111', 'BROTHER', 1),
  (2, 'bad-aadhaar', 'Shop', 'Bad Guarantor Ignored', 'bad', 'FRIEND', 1);

INSERT INTO `televerification_records` (`id`, `loan_application_id`, `applicant_overall_status`, `applicant_overall_remarks`, `verification_date`) VALUES
  (1, 1, 'VERIFIED', 'Synthetic tele call ok', '2026-01-01');

INSERT INTO `shop_verification_records` (`id`, `loan_application_id`, `shop_address_verified`, `business_activity_verified`, `shop_existence_verified`, `overall_status`, `remarks`, `verification_date`) VALUES
  (1, 1, b'1', b'1', b'1', 'APPROVED', 'Synthetic shop check ok', '2026-01-01');

INSERT INTO `processing_fee_records` (`id`, `loan_application_id`, `amount_paid`, `fee_percent`, `calculated_fee`) VALUES
  (1, 1, 450.0, 4.50, 450.00);

INSERT INTO `disbursement_records` (`id`, `agent_id`, `disbursed_amount`, `disbursement_date`, `loan_application_id`, `payment_method`, `transaction_reference`, `collection_agent_user_id`) VALUES
  (1, 1, 10000.0, '2026-01-01', 1, 'BANK_TRANSFER', 'DISB-SYN-001', '10001'),
  (2, 1, 10000.0, '2026-01-01', 4, 'CASH', NULL, '10001'),
  (3, 1, 10000.0, '2026-01-01', 5, 'CASH', NULL, '10001'),
  (4, 1, 10000.0, '2026-01-01', 6, 'CASH', NULL, '10001');

INSERT INTO `loan_schedule` (`id`, `loan_application_id`, `interest_rate`, `interest_rate_input`, `interest_basis`, `disbursed_amount`, `disbursed_date`, `interest_amount`, `total_amount`, `total_paid_amount`, `total_outstanding_amount`, `penalty_amount`, `tenure`, `status`, `loan_start_date`, `loan_end_date`) VALUES
  (1, 1, 24.0, 2.0000, 'MONTHLY', 10000.00, '2026-01-01', 600.00, 10600.00, 250.00, 10450.00, 100.00, 3, 'ACTIVE', '2026-01-02', '2026-04-01'),
  (2, 4, 24.0, 2.0000, 'MONTHLY', 10000.00, '2026-01-01', 600.00, 10600.00, 10600.00, 0.00, 0.00, 3, 'CLOSED', '2026-01-02', '2026-04-01'),
  (3, 5, 24.0, 2.0000, 'MONTHLY', 10000.00, '2026-01-01', 600.00, 10600.00, 12000.00, 0.00, 0.00, 3, 'ACTIVE', '2026-01-02', '2026-04-01'),
  (4, 6, 24.0, 2.0000, 'MONTHLY', 10000.00, '2026-01-01', 600.00, 10600.00, 0.00, 10600.00, 0.00, 3, 'ACTIVE', '2026-01-02', '2026-04-01');

INSERT INTO `penalty` (`id`, `create_date`, `update_date`, `update_by`, `loan_application_id`, `penalty_amount`, `paid_amount`, `penalty_period`, `status`, `reason`) VALUES
  (1, '2026-02-01 10:00:00', NULL, NULL, 1, 100.00, 100.00, '2026-02', 'PENALTY_PAID', 'Late instalment'),
  (2, '2026-02-02 10:00:00', '2026-02-03 10:00:00', 3, 1, 50.00, 0.00, '2026-03', 'PENALTY_WAIVED', 'Waived synthetic test');

INSERT INTO `loan_transaction` (`id`, `create_date`, `loan_application_id`, `paid_amount`, `transaction_type`, `payment_method`, `reference_number`, `collected_by_user_id`, `emi_only`) VALUES
  (1, '2026-02-05 11:00:00', 1, 250.00, 'PAYMENT_ADDED', 'CASH', NULL, '10001', 0),
  (2, '2026-02-10 12:00:00', 4, 10600.00, 'PAYMENT_ADDED', 'UPI', 'UTR-CLEAN-401', '10001', 0),
  (3, '2026-02-10 13:00:00', 5, 12000.00, 'PAYMENT_ADDED', 'CASH', NULL, '10001', 0);

INSERT INTO `agent_customer_assignments` (`id`, `agent_user_id`, `loan_application_id`, `loan_amount`, `allocation_type`, `valid_from`, `assigned_by`) VALUES
  (1, '10001', 1, 10000.0, 'PERMANENT', '2026-01-01', '10003'),
  (2, '10001', 4, 10000.0, 'PERMANENT', '2026-01-01', '10003');

INSERT INTO `customer` (`id`, `aadhaar_number`, `name`, `gender`, `marital_status`, `dob`, `phone`, `email`, `pan_number`, `address`, `district`, `state`, `pincode`, `business_name`, `business_type`, `needs_review`, `source_application_id`) VALUES
  (1, '999900001111', 'Synthetic Customer One', 'FEMALE', 'MARRIED', '1990-05-10', '+91 9876500001', 'cust1@example.test', 'ABCDE1234F', '10 Synthetic Road', 'Bengaluru', 'Test State Alpha', '560001', 'Alpha Mart', 'RETAIL', 0, 1),
  (2, '999900002222', 'Synthetic Dup Phone', 'MALE', 'SINGLE', '1992-01-15', '9876500001', NULL, NULL, '20 Synthetic Road', 'Bengaluru', 'Test State Alpha', '560002', 'Dup Store', 'RETAIL', 1, 2),
  (3, NULL, 'Synthetic Missing Aadhaar', 'FEMALE', 'MARRIED', '1988-08-20', '9876500003', NULL, NULL, '30 Synthetic Road', 'Bengaluru', 'Test State Alpha', '560003', 'No Aadhaar Shop', 'RETAIL', 1, 3),
  (4, '999900004444', 'Synthetic No Application', 'MALE', 'SINGLE', '1993-04-12', '9876500004', 'cust4@example.test', 'WXYZA5678B', '40 Synthetic Road', 'Bengaluru', 'Test State Alpha', '560004', 'Orphan Store', 'RETAIL', 0, NULL),
  (5, '999900005555', 'Synthetic Dup Pan', 'MALE', 'SINGLE', '1991-03-03', '9876500005', NULL, 'ABCDE1234F', '50 Synthetic Road', 'Bengaluru', 'Test State Alpha', '560005', 'Dup Pan Store', 'RETAIL', 0, 7),
  (6, '12345', 'Synthetic Bad Aadhaar', 'FEMALE', 'SINGLE', '1994-06-06', '9876500006', NULL, NULL, '60 Synthetic Road', 'Bengaluru', 'Test State Alpha', '560006', 'Bad Aadhaar Store', 'RETAIL', 0, 8);
