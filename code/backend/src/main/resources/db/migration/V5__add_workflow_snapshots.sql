-- Existing rows cannot be assigned a trustworthy workflow definition after the fact.
-- They are marked explicitly as legacy; no empty or current-template snapshot is invented.
ALTER TABLE workflow_instances
    ADD COLUMN definition_snapshot JSON NULL AFTER fixed_workflow_version_key,
    ADD COLUMN definition_snapshot_hash CHAR(71) NULL AFTER definition_snapshot,
    ADD COLUMN definition_snapshot_state VARCHAR(24) NOT NULL DEFAULT 'LEGACY_MISSING'
        AFTER definition_snapshot_hash;

ALTER TABLE workflow_instances
    ALTER COLUMN definition_snapshot_state DROP DEFAULT,
    ADD CONSTRAINT ck_instance_definition_snapshot_state
        CHECK (definition_snapshot_state IN ('READY', 'LEGACY_MISSING')),
    ADD CONSTRAINT ck_instance_definition_snapshot_shape CHECK (
        (definition_snapshot_state = 'LEGACY_MISSING'
            AND definition_snapshot IS NULL
            AND definition_snapshot_hash IS NULL)
        OR
        (definition_snapshot_state = 'READY'
            AND definition_snapshot IS NOT NULL
            AND definition_snapshot_hash REGEXP '^sha256:[0-9a-f]{64}$'
            AND JSON_TYPE(definition_snapshot) = 'OBJECT'
            AND JSON_UNQUOTE(JSON_EXTRACT(definition_snapshot, '$.schemaVersion')) = '1')
    );

ALTER TABLE workflow_instance_nodes
    ADD COLUMN node_definition_hash CHAR(71) NULL AFTER rule_snapshot,
    ADD COLUMN rule_snapshot_state VARCHAR(24) NOT NULL DEFAULT 'LEGACY_MISSING'
        AFTER node_definition_hash;

ALTER TABLE workflow_instance_nodes
    ALTER COLUMN rule_snapshot_state DROP DEFAULT,
    ADD CONSTRAINT ck_node_rule_snapshot_state
        CHECK (rule_snapshot_state IN ('READY', 'LEGACY_MISSING')),
    ADD CONSTRAINT ck_node_rule_snapshot_shape CHECK (
        rule_snapshot_state = 'LEGACY_MISSING'
        OR
        (rule_snapshot_state = 'READY'
            AND node_definition_hash REGEXP '^sha256:[0-9a-f]{64}$'
            AND JSON_TYPE(rule_snapshot) = 'OBJECT'
            AND JSON_UNQUOTE(JSON_EXTRACT(rule_snapshot, '$.schemaVersion')) = '1'
            AND JSON_UNQUOTE(JSON_EXTRACT(rule_snapshot, '$.nodeDefinitionHash'))
                = node_definition_hash)
    );

-- Existing rows were classified before these triggers existed. Future INSERT statements
-- cannot claim the historical LEGACY_MISSING escape hatch, even when bypassing MyBatis.
CREATE TRIGGER trg_workflow_instance_snapshot_ready
BEFORE INSERT ON workflow_instances
FOR EACH ROW
SET NEW.definition_snapshot_state = IF(
    NEW.definition_snapshot_state = 'READY', NEW.definition_snapshot_state, NULL
);

CREATE TRIGGER trg_workflow_node_snapshot_ready
BEFORE INSERT ON workflow_instance_nodes
FOR EACH ROW
SET NEW.rule_snapshot_state = IF(
    NEW.rule_snapshot_state = 'READY', NEW.rule_snapshot_state, NULL
);

-- A legacy row may be audited and promoted to READY. A READY row cannot be downgraded
-- to the compatibility state to erase its immutable snapshot evidence.
CREATE TRIGGER trg_workflow_instance_snapshot_no_downgrade
BEFORE UPDATE ON workflow_instances
FOR EACH ROW
SET NEW.definition_snapshot_state = IF(
    OLD.definition_snapshot_state = 'READY'
        AND NEW.definition_snapshot_state <> 'READY',
    NULL,
    NEW.definition_snapshot_state
);

CREATE TRIGGER trg_workflow_node_snapshot_no_downgrade
BEFORE UPDATE ON workflow_instance_nodes
FOR EACH ROW
SET NEW.rule_snapshot_state = IF(
    OLD.rule_snapshot_state = 'READY'
        AND NEW.rule_snapshot_state <> 'READY',
    NULL,
    NEW.rule_snapshot_state
);

-- Deliberately omitted until an authorized target-data audit proves there are no duplicates:
--   UNIQUE workflow_node_assignees(node_id)
--   UNIQUE workflow_node_tasks(node_id)
