-- T-42: permissions, ADMIN grants, default size settings, and menu item for group centres.
-- Tables sn_group.centre, centre_agent, centre_member, centre_size_request already exist from V26 (T-54).
SET @now = CURRENT_TIMESTAMP(3);

-- ===================================================================== permissions
INSERT INTO sn_core.permission (code, kind, parent_id, label, loan_type, sort_order, scope_applies, created_at, created_by) VALUES
 ('centre.view', 'SCREEN', NULL, 'Centres: list, details, members and history', 'GROUP', 320, 1, @now, 1),
 ('centre.hold', 'API',    NULL, 'Centres: hold as collection agent',           'GROUP', 326, 0, @now, 1);

INSERT INTO sn_core.permission (code, kind, parent_id, label, loan_type, sort_order, scope_applies, created_at, created_by)
SELECT v.code, 'BUTTON', p.id, v.label, 'GROUP', v.sort_order, 1, @now, 1
  FROM sn_core.permission p
  JOIN (          SELECT 'centre.create'         AS code, 'Centres: create a centre'                    AS label, 321 AS sort_order
        UNION ALL SELECT 'centre.edit',                   'Centres: edit details, status and agent',            322
        UNION ALL SELECT 'centre.members.manage',         'Centres: add/remove members and set leader',         323
        UNION ALL SELECT 'centre.size.request',           'Centres: request size increase',                     324
        UNION ALL SELECT 'centre.size.approve',           'Centres: approve or reject size requests',           325
       ) v
 WHERE p.code = 'centre.view';

INSERT INTO sn_core.role_permission (role_id, permission_id, scope, created_at, created_by)
SELECT r.id, p.id, 'ALL', @now, 1
  FROM sn_core.roles r
  JOIN sn_core.permission p
 WHERE r.code = 'ADMIN'
   AND p.code IN ('centre.view', 'centre.create', 'centre.edit', 'centre.members.manage',
                  'centre.size.request', 'centre.size.approve', 'centre.hold')
   AND NOT EXISTS (SELECT 1 FROM sn_core.role_permission x
                    WHERE x.role_id = r.id AND x.permission_id = p.id);

-- ===================================================================== app_setting defaults
INSERT INTO sn_core.app_setting (setting_key, setting_value, value_type, nullable, description, created_at, created_by) VALUES
 ('centre.default_min_members', '1',  'INT', 0, 'Default minimum members when creating a group centre', @now, 1),
 ('centre.default_max_members', '10', 'INT', 0, 'Default maximum members when creating a group centre', @now, 1);

-- ===================================================================== menu (top level, after members)
INSERT INTO sn_core.menu_item (item_key, kind, parent_id, label_key, label, path, icon, permission_id, loan_type, sort_order, phone_bar_allowed, created_at, created_by)
SELECT 'centres', 'ITEM', NULL, 'menu.centres', 'Centres', '/app/group/centres',
       'groups', p.id, 'GROUP', 320, 0, @now, 1
  FROM sn_core.permission p
 WHERE p.code = 'centre.view'
   AND NOT EXISTS (SELECT 1 FROM sn_core.menu_item m WHERE m.item_key = 'centres');
