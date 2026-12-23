-- backend/src/main/resources/db/migration/V25__T-20_collection_menu.sql
-- T-20: Collection screen menu entry under the Collection group (phone-bar eligible, sort 400 before Record receipt 401).
-- created_by = 1 (system user, T-07).

SET @now = CURRENT_TIMESTAMP(3);

INSERT INTO sn_core.menu_item (
    item_key, kind, parent_id, label_key, label, path, icon, permission_id, loan_type,
    sort_order, phone_bar_allowed, created_at, created_by
)
SELECT 'collection-screen', 'ITEM', g.id, 'menu.collection-screen', 'Collection',
       '/app/collection', 'rupee', p.id, 'BOTH', 400, 1, @now, 1
  FROM sn_core.menu_item g
  JOIN sn_core.permission p ON p.code = 'collection.view'
 WHERE g.item_key = 'collection'
   AND NOT EXISTS (SELECT 1 FROM sn_core.menu_item m WHERE m.item_key = 'collection-screen');
