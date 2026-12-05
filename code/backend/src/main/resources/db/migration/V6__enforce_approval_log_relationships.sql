-- Preserve unverifiable history, but require every new log to carry a relationship
-- that MySQL can validate across application -> instance -> node -> task.
ALTER TABLE workflow_node_tasks
    ADD CONSTRAINT uk_task_id_node UNIQUE (id, node_id);

ALTER TABLE approval_logs
    ADD COLUMN instance_id BIGINT NULL AFTER application_id,
    ADD COLUMN relationship_state VARCHAR(24) NOT NULL DEFAULT 'LEGACY_UNVERIFIED'
        AFTER instance_id;

-- Promote only rows whose complete relationship can be proven from existing keys.
UPDATE approval_logs l
JOIN workflow_instance_nodes n ON n.id = l.node_id
JOIN workflow_instances i ON i.id = n.instance_id AND i.application_id = l.application_id
LEFT JOIN workflow_node_tasks t ON t.id = l.task_id AND t.node_id = l.node_id
SET l.instance_id = i.id,
    l.relationship_state = 'READY'
WHERE l.node_id IS NOT NULL
  AND (l.task_id IS NULL OR t.id IS NOT NULL);

ALTER TABLE approval_logs
    ALTER COLUMN relationship_state DROP DEFAULT,
    ADD CONSTRAINT ck_log_relationship_state
        CHECK (relationship_state IN ('READY', 'LEGACY_UNVERIFIED')),
    ADD CONSTRAINT ck_log_relationship_shape CHECK (
        (relationship_state = 'READY'
            AND instance_id IS NOT NULL
            AND node_id IS NOT NULL)
        OR
        (relationship_state = 'LEGACY_UNVERIFIED'
            AND instance_id IS NULL)
    ),
    ADD CONSTRAINT fk_log_instance_application
        FOREIGN KEY (instance_id, application_id)
        REFERENCES workflow_instances (id, application_id),
    ADD CONSTRAINT fk_log_node_instance
        FOREIGN KEY (node_id, instance_id)
        REFERENCES workflow_instance_nodes (id, instance_id),
    ADD CONSTRAINT fk_log_task_node
        FOREIGN KEY (task_id, node_id)
        REFERENCES workflow_node_tasks (id, node_id);

-- Historical rows were classified above. Inserts after V6 may not use the legacy escape hatch.
CREATE TRIGGER trg_approval_log_relationship_ready
BEFORE INSERT ON approval_logs
FOR EACH ROW
SET NEW.relationship_state = IF(
    NEW.relationship_state = 'READY', NEW.relationship_state, NULL
);

-- Audited legacy rows may be promoted, but verified evidence cannot be downgraded.
CREATE TRIGGER trg_approval_log_relationship_no_downgrade
BEFORE UPDATE ON approval_logs
FOR EACH ROW
SET NEW.relationship_state = IF(
    OLD.relationship_state = 'READY'
        AND NEW.relationship_state <> 'READY',
    NULL,
    NEW.relationship_state
);
