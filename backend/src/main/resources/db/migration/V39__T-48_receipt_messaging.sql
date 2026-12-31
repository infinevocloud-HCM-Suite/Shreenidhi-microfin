-- backend/src/main/resources/db/migration/V39__T-48_receipt_messaging.sql
-- T-48: receipt SMS / WhatsApp send permission, ADMIN grant, and messaging settings.
-- sn_core.notification_outbox already exists from V2 (T-07). created_by = 1 (system user).

SET @now = CURRENT_TIMESTAMP(3);

SET @collection_view = (SELECT id FROM sn_core.permission WHERE code = 'collection.view');

INSERT INTO sn_core.permission (code, kind, parent_id, label, loan_type, sort_order, scope_applies, created_at, created_by)
SELECT 'collection.receipt.send', 'BUTTON', @collection_view,
       'Collection: send receipt by SMS or WhatsApp', 'BOTH', 405, 1, @now, 1
 WHERE NOT EXISTS (SELECT 1 FROM sn_core.permission WHERE code = 'collection.receipt.send');

INSERT INTO sn_core.role_permission (role_id, permission_id, scope, created_at, created_by)
SELECT r.id, p.id, 'ALL', @now, 1
  FROM sn_core.roles r
  JOIN sn_core.permission p
 WHERE r.code = 'ADMIN'
   AND p.code = 'collection.receipt.send'
   AND NOT EXISTS (SELECT 1 FROM sn_core.role_permission x
                    WHERE x.role_id = r.id AND x.permission_id = p.id);

INSERT INTO sn_core.app_setting (setting_key, setting_value, value_type, nullable, description, created_at, created_by)
SELECT v.k, v.val, v.t, v.n, v.d, @now, 1
  FROM (SELECT 'notify.receipt.auto_channel' AS k, 'NONE' AS val, 'TEXT' AS t, 0 AS n,
               'Auto-send posted receipts by SMS, WHATSAPP, BOTH, or NONE' AS d
        UNION ALL SELECT 'notify.sms.max_retries', '3', 'INT', 0,
               'Max retries after a failed SMS or WhatsApp send before marking FAILED'
        UNION ALL SELECT 'notify.sms.retry_delay_minutes', '15', 'INT', 0,
               'Minutes to wait between SMS or WhatsApp retry attempts'
        UNION ALL SELECT 'notify.receipt.company_name', 'Shreenidhi Finance', 'TEXT', 0,
               'Company display name included in customer receipt SMS/WhatsApp messages') v
 WHERE NOT EXISTS (SELECT 1 FROM sn_core.app_setting s WHERE s.setting_key = v.k);
