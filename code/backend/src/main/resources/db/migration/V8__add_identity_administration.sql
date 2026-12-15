ALTER TABLE users
    ADD COLUMN authorization_version BIGINT NOT NULL DEFAULT 0 AFTER status,
    ADD CONSTRAINT ck_users_authorization_version CHECK (authorization_version >= 0);

ALTER TABLE admin_audit_logs
    MODIFY COLUMN actor_id BIGINT NULL,
    ADD COLUMN actor_kind VARCHAR(16) NOT NULL DEFAULT 'USER' AFTER actor_id,
    ADD COLUMN actor_label VARCHAR(128) NULL AFTER actor_kind,
    ADD COLUMN operation_id CHAR(36) NULL AFTER actor_label,
    ADD INDEX idx_admin_audit_operation (operation_id),
    ADD CONSTRAINT ck_admin_audit_actor CHECK (
        (actor_kind = 'USER' AND actor_id IS NOT NULL AND actor_label IS NULL)
        OR (actor_kind = 'BOOTSTRAP' AND actor_id IS NULL AND actor_label IS NOT NULL)
    );

CREATE TABLE bootstrap_completion_records (
    marker_key VARCHAR(64) PRIMARY KEY,
    operation_id CHAR(36) NOT NULL,
    actor_label VARCHAR(128) NOT NULL,
    target_user_id BIGINT NOT NULL,
    reason VARCHAR(1000) NOT NULL,
    completed_at DATETIME(3) NULL,
    CONSTRAINT uk_bootstrap_operation UNIQUE (operation_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;
