-- backend/src/main/resources/db/migration/V38__T-53_centre_collection_permissions_menu.sql
-- T-53: group centre collection sheet permission, ADMIN grant, and Collection menu entry.
-- No sn_group DDL changes: tables exist from V26 (T-54). created_by = 1 (system user, T-07).

SET @now = CURRENT_TIMESTAMP(3);

-- ===================================================================== permissions
INSERT INTO sn_core.permission (code, kind, parent_id, label, loan_type, sort_order, scope_applies, created_at, created_by)
SELECT 'collection.centre_sheet.view', 'SCREEN', NULL,
       'Collection: view group centre collection sheet',
       'GROUP', 405, 1, @now, 1
 WHERE NOT EXISTS (SELECT 1 FROM sn_core.permission WHERE code = 'collection.centre_sheet.view');

INSERT INTO sn_core.role_permission (role_id, permission_id, scope, created_at, created_by)
SELECT r.id, p.id, 'ALL', @now, 1
  FROM sn_core.roles r
  JOIN sn_core.permission p
 WHERE r.code = 'ADMIN'
   AND p.code = 'collection.centre_sheet.view'
   AND NOT EXISTS (SELECT 1 FROM sn_core.role_permission x
                    WHERE x.role_id = r.id AND x.permission_id = p.id);

-- ===================================================================== menu (under Collection group, GROUP workspace only)
INSERT INTO sn_core.menu_item (
    item_key, kind, parent_id, label_key, label, path, icon, permission_id,
    loan_type, sort_order, phone_bar_allowed, created_at, created_by
)
SELECT 'centre-collection', 'ITEM', g.id, 'menu.centre-collection', 'Centre collection',
       '/app/collection/centre-sheet', 'rupee', p.id, 'GROUP', 407, 0, @now, 1
  FROM sn_core.menu_item g
  JOIN sn_core.permission p ON p.code = 'collection.centre_sheet.view'
 WHERE g.item_key = 'collection'
   AND NOT EXISTS (SELECT 1 FROM sn_core.menu_item m WHERE m.item_key = 'centre-collection');
