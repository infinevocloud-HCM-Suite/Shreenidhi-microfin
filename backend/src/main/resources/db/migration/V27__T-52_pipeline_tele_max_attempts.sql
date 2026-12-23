-- T-52: pipeline.tele_max_attempts setting (F5). Tables document_verification, document_check,
-- and tele_verification were created in V26 (T-54). created_by = 1 (system user, T-07).

SET @now = CURRENT_TIMESTAMP(3);

INSERT INTO sn_core.app_setting (setting_key, setting_value, value_type, nullable, description, created_at, created_by)
SELECT 'pipeline.tele_max_attempts', '3', 'INT', 0,
       'Failed tele-verification calls allowed per person before only VERIFIED or reject is accepted (F5)', @now, 1
 WHERE NOT EXISTS (SELECT 1 FROM sn_core.app_setting WHERE setting_key = 'pipeline.tele_max_attempts');
