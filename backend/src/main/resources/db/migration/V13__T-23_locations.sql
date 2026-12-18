-- backend/src/main/resources/db/migration/V13__T-23_locations.sql
-- T-23: uniqueness and type check on the location masters, location permissions, Locations menu entry.
-- created_by = 1 (system user, T-07).

ALTER TABLE sn_core.state
    ADD CONSTRAINT uk_state_name UNIQUE (name);

ALTER TABLE sn_core.region
    ADD CONSTRAINT uk_region_state_name UNIQUE (state_id, name);

ALTER TABLE sn_core.branch
    ADD CONSTRAINT uk_branch_region_name_type UNIQUE (region_id, name, loan_type),
    ADD CONSTRAINT uk_branch_receipt_prefix   UNIQUE (receipt_prefix),
    ADD CONSTRAINT ck_branch_loan_type        CHECK (loan_type IN ('BUSINESS', 'GROUP', 'BOTH'));

SET @now = CURRENT_TIMESTAMP(3);

INSERT INTO sn_core.permission (code, kind, parent_id, label, loan_type, sort_order, scope_applies, created_at, created_by) VALUES
 ('location.view', 'SCREEN', NULL, 'Locations',                                   'BOTH', 840, 0, @now, 1),
 ('location.read', 'API',    NULL, 'Read states, regions and branches (pickers)', 'BOTH', 845, 0, @now, 1);

SET @location_view = (SELECT id FROM sn_core.permission WHERE code = 'location.view');

INSERT INTO sn_core.permission (code, kind, parent_id, label, loan_type, sort_order, scope_applies, created_at, created_by) VALUES
 ('location.edit', 'BUTTON', @location_view, 'Add, edit, deactivate states, regions and branches', 'BOTH', 841, 0, @now, 1);

INSERT INTO sn_core.role_permission (role_id, permission_id, scope, created_at, created_by)
SELECT r.id, p.id, 'ALL', @now, 1
  FROM sn_core.roles r
  JOIN sn_core.permission p
 WHERE r.code = 'ADMIN'
   AND p.code IN ('location.view', 'location.edit', 'location.read')
   AND NOT EXISTS (SELECT 1 FROM sn_core.role_permission x
                    WHERE x.role_id = r.id AND x.permission_id = p.id);

INSERT INTO sn_core.menu_item (item_key, kind, parent_id, label_key, label, path, icon, permission_id, loan_type, sort_order, phone_bar_allowed, created_at, created_by)
SELECT 'locations', 'ITEM', g.id, 'menu.locations', 'Locations', '/app/locations', 'place', @location_view, 'BOTH', 840, 0, @now, 1
  FROM sn_core.menu_item g
 WHERE g.item_key = 'admin'
   AND NOT EXISTS (SELECT 1 FROM sn_core.menu_item m WHERE m.item_key = 'locations');
