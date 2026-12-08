-- backend/src/main/resources/db/migration/V12__T-47_stage_engine.sql
-- T-47: stage permissions and send-back barriers on sn_core.stage; insert-only stage history; pipeline catalogue rows.
-- created_by = 1 (system user, T-07).

SET @now = CURRENT_TIMESTAMP(3);

-- ------------------------------------------------------------------ catalogue (T-03 rule 1: mirrors PipelinePermissions)
INSERT INTO sn_core.permission (code, kind, parent_id, label, loan_type, sort_order, scope_applies, created_at, created_by) VALUES
 ('pipeline.stage.view',             'API', NULL, 'Read the stage list',                      'BOTH',     600, 0, @now, 1),
 ('pipeline.history.view',           'API', NULL, 'Read an application''s stage history',     'BOTH',     605, 1, @now, 1),
 ('pipeline.apply.act',              'API', NULL, 'Act on stage: Application',                'BOTH',     610, 1, @now, 1),
 ('pipeline.documents.act',          'API', NULL, 'Act on stage: Document verification',      'BOTH',     620, 1, @now, 1),
 ('pipeline.tele_verification.act',  'API', NULL, 'Act on stage: Tele-verification',          'BOTH',     630, 1, @now, 1),
 ('pipeline.fee.act',                'API', NULL, 'Act on stage: Processing fee',             'BOTH',     640, 1, @now, 1),
 ('pipeline.shop_verification.act',  'API', NULL, 'Act on stage: Shop verification',          'BUSINESS', 650, 1, @now, 1),
 ('pipeline.disbursement.act',       'API', NULL, 'Act on stage: Disbursement',               'BOTH',     660, 1, @now, 1);

INSERT INTO sn_core.role_permission (role_id, permission_id, scope, created_at, created_by)
SELECT r.id, p.id, 'ALL', @now, 1
  FROM sn_core.roles r
  JOIN sn_core.permission p
 WHERE r.code = 'ADMIN'
   AND p.code IN (
       'pipeline.stage.view', 'pipeline.history.view', 'pipeline.apply.act',
       'pipeline.documents.act', 'pipeline.tele_verification.act', 'pipeline.fee.act',
       'pipeline.shop_verification.act', 'pipeline.disbursement.act'
   )
   AND NOT EXISTS (
       SELECT 1 FROM sn_core.role_permission x WHERE x.role_id = r.id AND x.permission_id = p.id
   );

-- ------------------------------------------------------------------ stage: permission per stage, barrier
ALTER TABLE sn_core.stage
    ADD COLUMN send_back_barrier TINYINT(1) NOT NULL DEFAULT 0 AFTER sort_order;

UPDATE sn_core.stage
   SET permission_code = CONCAT('pipeline.', LOWER(code), '.act'),
       send_back_barrier = CASE WHEN code IN ('FEE', 'DISBURSEMENT') THEN 1 ELSE 0 END,
       updated_at = @now,
       updated_by = 1;

ALTER TABLE sn_core.stage
    MODIFY permission_code VARCHAR(80) NOT NULL,
    ADD CONSTRAINT ck_stage_loan_type CHECK (loan_type IN ('BUSINESS', 'GROUP')),
    ADD CONSTRAINT fk_stage_permission FOREIGN KEY (permission_code) REFERENCES sn_core.permission (code);

-- ------------------------------------------------------------------ history (insert-only for sn_app via AppGrantsFlywayCallback)
CREATE TABLE sn_core.stage_event (
    id                 BIGINT       NOT NULL AUTO_INCREMENT,
    loan_type          VARCHAR(30)  NOT NULL,                  -- BUSINESS, GROUP
    application_id     BIGINT       NOT NULL,                  -- sn_business.loan_application.id / sn_group.member_loan_application.id; no FK (cross-schema)
    seq                INT          NOT NULL,                  -- 1, 2, 3 … per application
    kind               VARCHAR(20)  NOT NULL,                  -- START, COMPLETE, SEND_BACK, REJECT
    from_stage         VARCHAR(30)  NULL,                      -- NULL only for START
    from_status        VARCHAR(20)  NULL,
    to_stage           VARCHAR(30)  NOT NULL,
    to_status          VARCHAR(20)  NOT NULL,                  -- PENDING, SENT_BACK, DONE, FAILED
    application_status VARCHAR(20)  NOT NULL,                  -- IN_PROGRESS, APPROVED, REJECTED, DISBURSED (after the event)
    at                 DATETIME(3)  NOT NULL,
    by_user_id         BIGINT       NOT NULL,                  -- users.id, from CurrentUser
    remarks            VARCHAR(500) NULL,                      -- required for SEND_BACK and REJECT (service rule)
    request_id         VARCHAR(64)  NULL,
    created_at DATETIME(3) NOT NULL, created_by BIGINT NOT NULL, updated_at DATETIME(3) NULL, updated_by BIGINT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_stage_event_seq (loan_type, application_id, seq),
    KEY ix_stage_event_stage (loan_type, to_stage, at),
    KEY ix_stage_event_user (by_user_id, at),
    CONSTRAINT ck_stage_event_loan_type  CHECK (loan_type IN ('BUSINESS', 'GROUP')),
    CONSTRAINT ck_stage_event_kind       CHECK (kind IN ('START', 'COMPLETE', 'SEND_BACK', 'REJECT')),
    CONSTRAINT ck_stage_event_to_status  CHECK (to_status IN ('PENDING', 'SENT_BACK', 'DONE', 'FAILED')),
    CONSTRAINT ck_stage_event_app_status CHECK (application_status IN ('IN_PROGRESS', 'APPROVED', 'REJECTED', 'DISBURSED'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
