-- T-10: penalty permissions, per-role waive limit (question N6), and menu item.
-- created_by = 1 (system user).

ALTER TABLE sn_core.roles
    ADD COLUMN penalty_waive_limit DECIMAL(15,2) NULL AFTER single_branch;   -- NULL = no limit

SET @now = CURRENT_TIMESTAMP(3);

INSERT INTO sn_core.permission (code, kind, parent_id, label, loan_type, sort_order, scope_applies, created_at, created_by) VALUES
 ('penalty.view', 'SCREEN', NULL, 'Penalties of a loan', 'BOTH', 540, 1, @now, 1);

SET @penalty_view = (SELECT id FROM sn_core.permission WHERE code = 'penalty.view');

INSERT INTO sn_core.permission (code, kind, parent_id, label, loan_type, sort_order, scope_applies, created_at, created_by) VALUES
 ('penalty.waive', 'BUTTON', @penalty_view, 'Waive a penalty (within the role limit)', 'BOTH', 541, 1, @now, 1);

INSERT INTO sn_core.role_permission (role_id, permission_id, scope, created_at, created_by)
SELECT r.id, p.id, 'ALL', @now, 1
  FROM sn_core.roles r
  JOIN sn_core.permission p
 WHERE r.code = 'ADMIN'
   AND p.code IN ('penalty.view', 'penalty.waive')
   AND NOT EXISTS (SELECT 1 FROM sn_core.role_permission x
                    WHERE x.role_id = r.id AND x.permission_id = p.id);

INSERT INTO sn_core.menu_item (item_key, kind, parent_id, label_key, label, path, icon, permission_id, loan_type, sort_order, phone_bar_allowed, created_at, created_by)
SELECT 'penalties', 'ITEM', g.id, 'menu.penalties', 'Penalties', '/app/penalties', 'report', p.id, 'BOTH', 402, 0, @now, 1
  FROM sn_core.menu_item g
  JOIN sn_core.permission p ON p.code = 'penalty.view'
 WHERE g.item_key = 'collection'
   AND NOT EXISTS (SELECT 1 FROM sn_core.menu_item m WHERE m.item_key = 'penalties');
