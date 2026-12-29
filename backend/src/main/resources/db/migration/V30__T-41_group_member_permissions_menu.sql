-- T-41: permissions, ADMIN grants, occupation lookup values, and menu item for group members.
-- Tables sn_group.member, nominee, member_file and loan_account FK already exist from V26 (T-54).
SET @now = CURRENT_TIMESTAMP(3);

-- ===================================================================== permissions
INSERT INTO sn_core.permission (code, kind, parent_id, label, loan_type, sort_order, scope_applies, created_at, created_by) VALUES
 ('member.view',   'SCREEN', NULL, 'Members: list, profile and files',                 'GROUP', 310, 1, @now, 1),
 ('member.lookup', 'API',    NULL, 'Members: look up by Aadhaar or phone (all branches)', 'GROUP', 317, 0, @now, 1);
INSERT INTO sn_core.permission (code, kind, parent_id, label, loan_type, sort_order, scope_applies, created_at, created_by)
SELECT v.code, 'BUTTON', p.id, v.label, 'GROUP', v.sort_order, v.scope_applies, @now, 1
  FROM sn_core.permission p
  JOIN (          SELECT 'member.create' AS code, 'Members: add a member and nominee' AS label, 311 AS sort_order, 1 AS scope_applies
        UNION ALL SELECT 'member.edit',           'Members: edit profile, nominee, and files',                         312, 1
        UNION ALL SELECT 'member.edit_identity',  'Members: change identity details (member and nominee)',             313, 1
        UNION ALL SELECT 'member.status',         'Members: set active, inactive or blacklisted',                      314, 1
        UNION ALL SELECT 'member.view_full_id',   'Members: see full Aadhaar and PAN',                                 315, 0
       ) v
 WHERE p.code = 'member.view';

INSERT INTO sn_core.role_permission (role_id, permission_id, scope, created_at, created_by)
SELECT r.id, p.id, 'ALL', @now, 1
  FROM sn_core.roles r
  JOIN sn_core.permission p
 WHERE r.code = 'ADMIN'
   AND p.code IN ('member.view', 'member.create', 'member.edit', 'member.edit_identity',
                  'member.status', 'member.view_full_id', 'member.lookup')
   AND NOT EXISTS (SELECT 1 FROM sn_core.role_permission x
                    WHERE x.role_id = r.id AND x.permission_id = p.id);

-- ===================================================================== occupation lookup seed
INSERT INTO sn_core.lookup_value (lookup_type_id, code, label, sort_order, created_at, created_by)
SELECT t.id, v.code, v.label, v.sort_order, @now, 1
  FROM sn_core.lookup_type t
  JOIN (          SELECT 'AGRICULTURE' AS code, 'Agriculture' AS label, 1 AS sort_order
        UNION ALL SELECT 'TAILORING',           'Tailoring',            2
        UNION ALL SELECT 'TRADING',             'Trading',              3
        UNION ALL SELECT 'DAIRY',               'Dairy',                4
        UNION ALL SELECT 'LABOUR',              'Labour',               5
        UNION ALL SELECT 'OTHER',               'Other',                6
       ) v
 WHERE t.code = 'OCCUPATION'
   AND NOT EXISTS (SELECT 1 FROM sn_core.lookup_value x
                    WHERE x.lookup_type_id = t.id AND x.code = v.code);

-- ===================================================================== menu (top level, after home)
INSERT INTO sn_core.menu_item (item_key, kind, parent_id, label_key, label, path, icon, permission_id, loan_type, sort_order, phone_bar_allowed, created_at, created_by)
SELECT 'members', 'ITEM', NULL, 'menu.members', 'Members', '/app/group/members',
       'people', p.id, 'GROUP', 310, 0, @now, 1
  FROM sn_core.permission p
 WHERE p.code = 'member.view'
   AND NOT EXISTS (SELECT 1 FROM sn_core.menu_item m WHERE m.item_key = 'members');
