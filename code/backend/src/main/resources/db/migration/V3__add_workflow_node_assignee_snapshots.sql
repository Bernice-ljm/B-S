-- Approval tasks cannot be mapped safely when their original assignee is unknown.
-- This temporary-table CHECK deliberately aborts before the first persistent DDL.
CREATE TEMPORARY TABLE v3_task_precheck (
    task_count BIGINT NOT NULL,
    CONSTRAINT ck_v3_task_table_empty CHECK (task_count = 0)
);

INSERT INTO v3_task_precheck (task_count)
SELECT COUNT(*) FROM workflow_node_tasks;

DROP TEMPORARY TABLE v3_task_precheck;

ALTER TABLE position_assignments
    ADD CONSTRAINT uk_assignment_id_user UNIQUE (id, user_id);

CREATE TABLE workflow_node_assignees (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    node_id BIGINT NOT NULL,
    assignee_id BIGINT NOT NULL,
    assignee_sequence_no INT NOT NULL,
    resolution_type VARCHAR(32) NOT NULL,
    source_assignment_id BIGINT NULL,
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    CONSTRAINT uk_node_snapshot_assignee UNIQUE (node_id, assignee_id),
    CONSTRAINT uk_node_snapshot_sequence UNIQUE (node_id, assignee_sequence_no),
    CONSTRAINT uk_snapshot_identity UNIQUE (id, node_id, assignee_id),
    INDEX idx_snapshot_assignee_node (assignee_id, node_id),
    CONSTRAINT fk_snapshot_node FOREIGN KEY (node_id) REFERENCES workflow_instance_nodes (id),
    CONSTRAINT fk_snapshot_assignee FOREIGN KEY (assignee_id) REFERENCES users (id),
    CONSTRAINT fk_snapshot_assignment_user
        FOREIGN KEY (source_assignment_id, assignee_id)
        REFERENCES position_assignments (id, user_id),
    CONSTRAINT ck_snapshot_sequence CHECK (assignee_sequence_no > 0),
    CONSTRAINT ck_snapshot_resolution
        CHECK (resolution_type IN ('DIRECT_USER', 'POSITION_ASSIGNMENT')),
    CONSTRAINT ck_snapshot_source CHECK (
        (resolution_type = 'DIRECT_USER' AND source_assignment_id IS NULL)
        OR (resolution_type = 'POSITION_ASSIGNMENT' AND source_assignment_id IS NOT NULL)
    )
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

ALTER TABLE workflow_node_tasks
    ADD COLUMN assignee_snapshot_id BIGINT NULL AFTER node_id,
    ADD COLUMN initial_assignee_id BIGINT NULL AFTER assignee_snapshot_id;

CREATE TEMPORARY TABLE v3_task_mapping_precheck (
    unmapped_task_count BIGINT NOT NULL,
    CONSTRAINT ck_v3_task_mapping_complete CHECK (unmapped_task_count = 0)
);

INSERT INTO v3_task_mapping_precheck (unmapped_task_count)
SELECT COUNT(*)
FROM workflow_node_tasks
WHERE assignee_snapshot_id IS NULL OR initial_assignee_id IS NULL;

DROP TEMPORARY TABLE v3_task_mapping_precheck;

ALTER TABLE workflow_node_tasks
    MODIFY assignee_snapshot_id BIGINT NOT NULL,
    MODIFY initial_assignee_id BIGINT NOT NULL,
    ADD CONSTRAINT uk_task_snapshot UNIQUE (assignee_snapshot_id),
    ADD CONSTRAINT fk_task_snapshot_identity
        FOREIGN KEY (assignee_snapshot_id, node_id, initial_assignee_id)
        REFERENCES workflow_node_assignees (id, node_id, assignee_id),
    ADD CONSTRAINT ck_task_initial_assignment CHECK (
        transferred_from_id IS NOT NULL OR assignee_id = initial_assignee_id
    );
