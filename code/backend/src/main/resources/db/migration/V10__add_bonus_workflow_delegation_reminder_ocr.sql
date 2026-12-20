-- Formal coursework extension. V9 remains deferred and is intentionally absent from the
-- production artifact; Flyway upgrades V8 databases directly to V10.

-- Copy provenance is independent from the business source referenced by a
-- reimbursement. Reusing source_application_id for both relationships made a
-- copied reimbursement unable to retain both links.
ALTER TABLE applications
    ADD COLUMN copied_from_application_id BIGINT NULL AFTER source_application_id,
    ADD INDEX idx_application_copied_from (copied_from_application_id),
    ADD CONSTRAINT fk_application_copied_from
        FOREIGN KEY (copied_from_application_id) REFERENCES applications (id);

CREATE TABLE approval_delegations (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    delegator_id BIGINT NOT NULL,
    delegate_id BIGINT NOT NULL,
    department_id BIGINT NOT NULL,
    starts_at DATETIME(3) NOT NULL,
    ends_at DATETIME(3) NOT NULL,
    status VARCHAR(16) NOT NULL DEFAULT 'ACTIVE',
    reason VARCHAR(1000) NOT NULL,
    revoked_reason VARCHAR(1000) NULL,
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    revoked_at DATETIME(3) NULL,
    INDEX idx_delegation_owner_period (delegator_id, status, starts_at, ends_at),
    INDEX idx_delegation_delegate_period (delegate_id, status, starts_at, ends_at),
    CONSTRAINT fk_delegation_delegator FOREIGN KEY (delegator_id) REFERENCES users (id),
    CONSTRAINT fk_delegation_delegate FOREIGN KEY (delegate_id) REFERENCES users (id),
    CONSTRAINT fk_delegation_department FOREIGN KEY (department_id) REFERENCES departments (id),
    CONSTRAINT ck_delegation_distinct_users CHECK (delegator_id <> delegate_id),
    CONSTRAINT ck_delegation_period CHECK (starts_at < ends_at),
    CONSTRAINT ck_delegation_status CHECK (status IN ('ACTIVE', 'REVOKED', 'EXPIRED')),
    CONSTRAINT ck_delegation_revocation CHECK (
        (status = 'REVOKED' AND revoked_at IS NOT NULL AND revoked_reason IS NOT NULL)
        OR (status <> 'REVOKED' AND revoked_at IS NULL AND revoked_reason IS NULL)
    )
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;
-- End of V10 migration.
ALTER TABLE notifications
    MODIFY application_id BIGINT NULL,
    ADD COLUMN delegation_id BIGINT NULL AFTER application_id,
    ADD INDEX idx_notification_delegation (delegation_id),
    ADD CONSTRAINT fk_notification_delegation FOREIGN KEY (delegation_id) REFERENCES approval_delegations (id),
    ADD CONSTRAINT ck_notification_scope CHECK (
        (application_id IS NOT NULL AND delegation_id IS NULL)
        OR (application_id IS NULL AND delegation_id IS NOT NULL)
    );

ALTER TABLE workflow_node_tasks
    ADD COLUMN delegation_id BIGINT NULL AFTER transferred_from_id,
    ADD COLUMN due_at DATETIME(3) NULL AFTER delegation_id,
    ADD COLUMN reminder_count INT NOT NULL DEFAULT 0 AFTER due_at,
    ADD COLUMN last_reminded_at DATETIME(3) NULL AFTER reminder_count,
    ADD INDEX idx_task_reminder_scan (status, due_at, last_reminded_at, id),
    ADD CONSTRAINT fk_task_delegation FOREIGN KEY (delegation_id) REFERENCES approval_delegations (id),
    ADD CONSTRAINT ck_task_reminder_count CHECK (reminder_count >= 0),
    ADD CONSTRAINT ck_task_delegation_shape CHECK (
        (delegation_id IS NULL AND (
            (transferred_from_id IS NULL AND assignee_id = initial_assignee_id)
            OR (transferred_from_id = initial_assignee_id AND assignee_id <> initial_assignee_id)
        ))
        OR (delegation_id IS NOT NULL AND transferred_from_id = initial_assignee_id
            AND assignee_id <> initial_assignee_id)
    );

CREATE TABLE task_reminder_events (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    task_id BIGINT NOT NULL,
    reminder_no INT NOT NULL,
    recipient_id BIGINT NOT NULL,
    due_at DATETIME(3) NOT NULL,
    sent_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    CONSTRAINT uk_task_reminder_no UNIQUE (task_id, reminder_no),
    INDEX idx_task_reminder_recipient (recipient_id, sent_at),
    CONSTRAINT fk_reminder_task FOREIGN KEY (task_id) REFERENCES workflow_node_tasks (id),
    CONSTRAINT fk_reminder_recipient FOREIGN KEY (recipient_id) REFERENCES users (id),
    CONSTRAINT ck_reminder_no CHECK (reminder_no > 0)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

CREATE TABLE delegated_approval_audits (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    approval_log_id BIGINT NOT NULL,
    delegation_id BIGINT NOT NULL,
    responsible_assignee_id BIGINT NOT NULL,
    actual_actor_id BIGINT NOT NULL,
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    CONSTRAINT uk_delegated_audit_log UNIQUE (approval_log_id),
    CONSTRAINT fk_delegated_audit_log FOREIGN KEY (approval_log_id) REFERENCES approval_logs (id),
    CONSTRAINT fk_delegated_audit_delegation FOREIGN KEY (delegation_id) REFERENCES approval_delegations (id),
    CONSTRAINT fk_delegated_audit_responsible FOREIGN KEY (responsible_assignee_id) REFERENCES users (id),
    CONSTRAINT fk_delegated_audit_actor FOREIGN KEY (actual_actor_id) REFERENCES users (id),
    CONSTRAINT ck_delegated_audit_actors CHECK (responsible_assignee_id <> actual_actor_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

CREATE TABLE receipt_ocr_jobs (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    attachment_id BIGINT NOT NULL,
    requested_by BIGINT NOT NULL,
    attachment_sha256 CHAR(64) NOT NULL,
    attempt_no INT NOT NULL,
    status VARCHAR(32) NOT NULL,
    engine_name VARCHAR(64) NULL,
    engine_version VARCHAR(128) NULL,
    extracted_fields JSON NULL,
    confidence_fields JSON NULL,
    confirmed_fields JSON NULL,
    error_code VARCHAR(64) NULL,
    requested_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    started_at DATETIME(3) NULL,
    recognized_at DATETIME(3) NULL,
    confirmed_by BIGINT NULL,
    confirmed_at DATETIME(3) NULL,
    updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    CONSTRAINT uk_ocr_attachment_attempt UNIQUE (attachment_id, attempt_no),
    INDEX idx_ocr_queue (status, requested_at, id),
    INDEX idx_ocr_requester (requested_by, requested_at),
    CONSTRAINT fk_ocr_attachment FOREIGN KEY (attachment_id) REFERENCES attachments (id),
    CONSTRAINT fk_ocr_requester FOREIGN KEY (requested_by) REFERENCES users (id),
    CONSTRAINT fk_ocr_confirmer FOREIGN KEY (confirmed_by) REFERENCES users (id),
    CONSTRAINT ck_ocr_attempt CHECK (attempt_no > 0),
    CONSTRAINT ck_ocr_status CHECK (status IN (
        'OCR_PENDING', 'OCR_PROCESSING', 'OCR_REVIEW_REQUIRED',
        'CONFIRMED', 'REJECTED', 'OCR_FAILED'
    )),
    CONSTRAINT ck_ocr_confirmation CHECK (
        (status = 'CONFIRMED' AND confirmed_by IS NOT NULL AND confirmed_at IS NOT NULL
            AND confirmed_fields IS NOT NULL)
        OR (status <> 'CONFIRMED')
    )
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;
