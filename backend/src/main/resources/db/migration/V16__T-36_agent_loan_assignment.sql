-- backend/src/main/resources/db/migration/V16__T-36_agent_loan_assignment.sql
-- T-36: agent-to-loan assignment (features I1, I2, K3), its permissions and menu item.
-- created_by = 1 (system user).

SET @now = CURRENT_TIMESTAMP(3);

CREATE TABLE sn_business.agent_loan_assignment (
    id                      BIGINT       NOT NULL AUTO_INCREMENT,
    loan_id                 BIGINT       NOT NULL,
    agent_user_id           BIGINT       NOT NULL,              -- sn_core.users (no cross-schema FK)
    kind                    VARCHAR(20)  NOT NULL,              -- PERMANENT, TEMPORARY
    start_date              DATE         NOT NULL,
    end_date                DATE         NULL,                  -- last day counted; start_date - 1 = never counted
    planned_end_date        DATE         NULL,                  -- TEMPORARY only
    revert_to_agent_user_id BIGINT       NULL,                  -- TEMPORARY only; NULL = back to the pool
    reason                  VARCHAR(200) NULL,
    ended_at                DATETIME(3)  NULL,
    ended_by                BIGINT       NULL,
    end_reason              VARCHAR(20)  NULL,
    open_loan_id            BIGINT AS (IF(ended_at IS NULL, loan_id, NULL)) STORED,
    migrated_from           VARCHAR(50)  NULL,                  -- legacy agent_customer_assignments.id (T-13)
    created_at DATETIME(3) NOT NULL, created_by BIGINT NOT NULL, updated_at DATETIME(3) NULL, updated_by BIGINT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_agent_loan_assignment_open (open_loan_id),
    KEY ix_agent_loan_assignment_loan (loan_id, start_date),
    KEY ix_agent_loan_assignment_agent (agent_user_id, start_date, end_date),
    KEY ix_agent_loan_assignment_cover (kind, ended_at, planned_end_date),
    CONSTRAINT fk_agent_loan_assignment_loan FOREIGN KEY (loan_id) REFERENCES sn_business.loan_account (id),
    CONSTRAINT ck_agent_loan_assignment_kind CHECK (kind IN ('PERMANENT','TEMPORARY')),
    CONSTRAINT ck_agent_loan_assignment_planned CHECK (
        (kind = 'PERMANENT' AND planned_end_date IS NULL AND revert_to_agent_user_id IS NULL)
     OR (kind = 'TEMPORARY' AND planned_end_date IS NOT NULL AND planned_end_date >= start_date)),
    CONSTRAINT ck_agent_loan_assignment_ended CHECK (
        (ended_at IS NULL AND ended_by IS NULL AND end_reason IS NULL)
     OR (ended_at IS NOT NULL AND ended_by IS NOT NULL AND end_reason IS NOT NULL AND end_date IS NOT NULL)),
    CONSTRAINT ck_agent_loan_assignment_end_date CHECK (
        end_date IS NULL OR end_date >= DATE_SUB(start_date, INTERVAL 1 DAY)),
    CONSTRAINT ck_agent_loan_assignment_end_reason CHECK (
        end_reason IS NULL OR end_reason IN ('MOVED','REMOVED','REVERTED','COVER_ENDED','LOAN_CLOSED','MIGRATED'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- ===================================================================== permissions
INSERT INTO sn_core.permission (code, kind, parent_id, label, loan_type, sort_order, scope_applies, created_at, created_by) VALUES
 ('agent_assignment.view', 'SCREEN', NULL, 'Agent allocation: view agents, loans and history', 'BUSINESS', 420, 1, @now, 1),
 ('agent_assignment.hold', 'API',    NULL, 'Agent allocation: can hold loans (field agent)',    'BUSINESS', 423, 0, @now, 1);
INSERT INTO sn_core.permission (code, kind, parent_id, label, loan_type, sort_order, scope_applies, created_at, created_by)
SELECT 'agent_assignment.manage', 'BUTTON', p.id, 'Agent allocation: assign, move, remove, end cover', 'BUSINESS', 421, 1, @now, 1
  FROM sn_core.permission p
 WHERE p.code = 'agent_assignment.view';

INSERT INTO sn_core.role_permission (role_id, permission_id, scope, created_at, created_by)
SELECT r.id, p.id, 'ALL', @now, 1
  FROM sn_core.roles r
  JOIN sn_core.permission p
 WHERE r.code = 'ADMIN'
   AND p.code IN ('agent_assignment.view', 'agent_assignment.manage')
   AND NOT EXISTS (SELECT 1 FROM sn_core.role_permission x
                    WHERE x.role_id = r.id AND x.permission_id = p.id);

-- ===================================================================== menu
INSERT INTO sn_core.menu_item (item_key, kind, parent_id, label_key, label, path, icon, permission_id, loan_type, sort_order, phone_bar_allowed, created_at, created_by)
SELECT 'agent-allocation', 'ITEM', g.id, 'menu.agent-allocation', 'Agent allocation', '/app/business/agent-allocation',
       'people', p.id, 'BUSINESS', 405, 0, @now, 1
  FROM sn_core.menu_item g
  JOIN sn_core.permission p ON p.code = 'agent_assignment.view'
 WHERE g.item_key = 'collection'
   AND NOT EXISTS (SELECT 1 FROM sn_core.menu_item m WHERE m.item_key = 'agent-allocation');
