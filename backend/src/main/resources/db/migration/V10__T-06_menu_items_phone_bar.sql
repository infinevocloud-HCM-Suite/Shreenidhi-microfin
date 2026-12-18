-- backend/src/main/resources/db/migration/V10__T-06_menu_items_phone_bar.sql
-- T-06: server-side menu tree, per-role phone shortcuts, the implicit menu permission, first menu rows.
-- created_by = 1 (system user, T-07). Later tickets add their own menu_item rows.

CREATE TABLE sn_core.menu_item (
    id                BIGINT       NOT NULL AUTO_INCREMENT,
    item_key          VARCHAR(60)  NOT NULL,
    kind              VARCHAR(10)  NOT NULL,
    parent_id         BIGINT       NULL,
    label_key         VARCHAR(80)  NOT NULL,
    label             VARCHAR(120) NOT NULL,
    path              VARCHAR(120) NULL,
    icon              VARCHAR(40)  NOT NULL,
    permission_id     BIGINT       NULL,
    loan_type         VARCHAR(30)  NOT NULL,
    sort_order        INT          NOT NULL DEFAULT 0,
    phone_bar_allowed TINYINT(1)   NOT NULL DEFAULT 1,
    created_at        DATETIME(3)  NOT NULL,
    created_by        BIGINT       NOT NULL,
    updated_at        DATETIME(3)  NULL,
    updated_by        BIGINT       NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_menu_item_key (item_key),
    UNIQUE KEY uk_menu_item_path_type (path, loan_type),
    KEY ix_menu_item_parent (parent_id),
    KEY ix_menu_item_permission (permission_id),
    CONSTRAINT fk_menu_item_parent     FOREIGN KEY (parent_id)     REFERENCES sn_core.menu_item (id),
    CONSTRAINT fk_menu_item_permission FOREIGN KEY (permission_id) REFERENCES sn_core.permission (id),
    CONSTRAINT ck_menu_item_kind       CHECK (kind IN ('GROUP', 'ITEM')),
    CONSTRAINT ck_menu_item_loan_type  CHECK (loan_type IN ('BUSINESS', 'GROUP', 'BOTH')),
    CONSTRAINT ck_menu_item_path       CHECK ((kind = 'GROUP' AND path IS NULL) OR (kind = 'ITEM' AND path LIKE '/app/%'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE sn_core.role_phone_bar (
    id           BIGINT      NOT NULL AUTO_INCREMENT,
    role_id      BIGINT      NOT NULL,
    menu_item_id BIGINT      NOT NULL,
    slot         TINYINT     NOT NULL,
    created_at   DATETIME(3) NOT NULL,
    created_by   BIGINT      NOT NULL,
    updated_at   DATETIME(3) NULL,
    updated_by   BIGINT      NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_role_phone_bar_slot (role_id, slot),
    UNIQUE KEY uk_role_phone_bar_item (role_id, menu_item_id),
    KEY ix_role_phone_bar_item (menu_item_id),
    CONSTRAINT fk_role_phone_bar_role FOREIGN KEY (role_id)      REFERENCES sn_core.roles (id),
    CONSTRAINT fk_role_phone_bar_item FOREIGN KEY (menu_item_id) REFERENCES sn_core.menu_item (id),
    CONSTRAINT ck_role_phone_bar_slot CHECK (slot BETWEEN 1 AND 4)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

SET @now = CURRENT_TIMESTAMP(3);
SET @account_view = (SELECT id FROM sn_core.permission WHERE code = 'account.view');

INSERT INTO sn_core.permission (code, kind, parent_id, label, loan_type, sort_order, scope_applies, created_at, created_by) VALUES
 ('account.menu.view', 'API', @account_view, 'Load own menu and phone bar', 'BOTH', 804, 0, @now, 1);

INSERT INTO sn_core.role_permission (role_id, permission_id, scope, created_at, created_by)
SELECT r.id, p.id, 'ALL', @now, 1 FROM sn_core.roles r JOIN sn_core.permission p
 WHERE r.code = 'ADMIN' AND p.code IN ('account.menu.view')
   AND NOT EXISTS (SELECT 1 FROM sn_core.role_permission x WHERE x.role_id = r.id AND x.permission_id = p.id);

-- Top level and groups
INSERT INTO sn_core.menu_item (item_key, kind, parent_id, label_key, label, path, icon, permission_id, loan_type, sort_order, phone_bar_allowed, created_at, created_by) VALUES
 ('home',     'ITEM',  NULL, 'menu.home',     'Home',           '/app/home', 'home',  (SELECT id FROM sn_core.permission WHERE code = 'home.view'), 'BOTH', 10,  1, @now, 1),
 ('admin',    'GROUP', NULL, 'menu.admin',    'Administration', NULL,        'admin', NULL,                                                          'BOTH', 800, 0, @now, 1),
 ('settings', 'GROUP', NULL, 'menu.settings', 'Settings',       NULL,        'tune',  NULL,                                                          'BOTH', 900, 0, @now, 1);

SET @g_admin    = (SELECT id FROM sn_core.menu_item WHERE item_key = 'admin');
SET @g_settings = (SELECT id FROM sn_core.menu_item WHERE item_key = 'settings');

INSERT INTO sn_core.menu_item (item_key, kind, parent_id, label_key, label, path, icon, permission_id, loan_type, sort_order, phone_bar_allowed, created_at, created_by) VALUES
 ('users',         'ITEM', @g_admin,    'menu.users',         'Users',         '/app/users',         'people', (SELECT id FROM sn_core.permission WHERE code = 'user.view'),     'BOTH', 810, 0, @now, 1),
 ('roles',         'ITEM', @g_admin,    'menu.roles',         'Roles',         '/app/roles',         'shield', (SELECT id FROM sn_core.permission WHERE code = 'role.view'),     'BOTH', 820, 0, @now, 1),
 ('loan-settings', 'ITEM', @g_settings, 'menu.loan-settings', 'Loan Settings', '/app/settings/loan', 'tune',   (SELECT id FROM sn_core.permission WHERE code = 'settings.view'), 'BOTH', 910, 0, @now, 1);
