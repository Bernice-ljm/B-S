-- Draft versions remain editable. Once published, their definition is immutable;
-- the only supported version transition is PUBLISHED -> DISABLED.
CREATE TRIGGER trg_template_version_immutable_update
BEFORE UPDATE ON workflow_template_versions
FOR EACH ROW
BEGIN
    IF OLD.status <> 'DRAFT'
       AND NOT (
           OLD.status = 'PUBLISHED'
           AND NEW.status = 'DISABLED'
           AND NEW.id = OLD.id
           AND NEW.template_id = OLD.template_id
           AND NEW.version_no = OLD.version_no
           AND NEW.department_scope <=> OLD.department_scope
           AND NEW.published_at <=> OLD.published_at
           AND NEW.created_by = OLD.created_by
           AND NEW.created_at = OLD.created_at
       ) THEN
        SIGNAL SQLSTATE '45000'
            SET MESSAGE_TEXT = 'published workflow template version is immutable';
    END IF;
END;

CREATE TRIGGER trg_template_version_immutable_delete
BEFORE DELETE ON workflow_template_versions
FOR EACH ROW
BEGIN
    IF OLD.status <> 'DRAFT' THEN
        SIGNAL SQLSTATE '45000'
            SET MESSAGE_TEXT = 'published workflow template version cannot be deleted';
    END IF;
END;

CREATE TRIGGER trg_template_field_immutable_insert
BEFORE INSERT ON template_fields
FOR EACH ROW
BEGIN
    IF (SELECT status FROM workflow_template_versions WHERE id = NEW.template_version_id) <> 'DRAFT' THEN
        SIGNAL SQLSTATE '45000'
            SET MESSAGE_TEXT = 'published workflow template fields are immutable';
    END IF;
END;

CREATE TRIGGER trg_template_field_immutable_update
BEFORE UPDATE ON template_fields
FOR EACH ROW
BEGIN
    IF OLD.template_version_id <> NEW.template_version_id
       OR (SELECT status FROM workflow_template_versions WHERE id = OLD.template_version_id) <> 'DRAFT' THEN
        SIGNAL SQLSTATE '45000'
            SET MESSAGE_TEXT = 'published workflow template fields are immutable';
    END IF;
END;

CREATE TRIGGER trg_template_field_immutable_delete
BEFORE DELETE ON template_fields
FOR EACH ROW
BEGIN
    IF (SELECT status FROM workflow_template_versions WHERE id = OLD.template_version_id) <> 'DRAFT' THEN
        SIGNAL SQLSTATE '45000'
            SET MESSAGE_TEXT = 'published workflow template fields are immutable';
    END IF;
END;

CREATE TRIGGER trg_template_node_immutable_insert
BEFORE INSERT ON template_nodes
FOR EACH ROW
BEGIN
    IF (SELECT status FROM workflow_template_versions WHERE id = NEW.template_version_id) <> 'DRAFT' THEN
        SIGNAL SQLSTATE '45000'
            SET MESSAGE_TEXT = 'published workflow template nodes are immutable';
    END IF;
END;

CREATE TRIGGER trg_template_node_immutable_update
BEFORE UPDATE ON template_nodes
FOR EACH ROW
BEGIN
    IF OLD.template_version_id <> NEW.template_version_id
       OR (SELECT status FROM workflow_template_versions WHERE id = OLD.template_version_id) <> 'DRAFT' THEN
        SIGNAL SQLSTATE '45000'
            SET MESSAGE_TEXT = 'published workflow template nodes are immutable';
    END IF;
END;

CREATE TRIGGER trg_template_node_immutable_delete
BEFORE DELETE ON template_nodes
FOR EACH ROW
BEGIN
    IF (SELECT status FROM workflow_template_versions WHERE id = OLD.template_version_id) <> 'DRAFT' THEN
        SIGNAL SQLSTATE '45000'
            SET MESSAGE_TEXT = 'published workflow template nodes are immutable';
    END IF;
END;

CREATE TRIGGER trg_template_scope_immutable_insert
BEFORE INSERT ON workflow_template_version_departments
FOR EACH ROW
BEGIN
    IF (SELECT status FROM workflow_template_versions WHERE id = NEW.template_version_id) <> 'DRAFT' THEN
        SIGNAL SQLSTATE '45000'
            SET MESSAGE_TEXT = 'published workflow template department scope is immutable';
    END IF;
END;

CREATE TRIGGER trg_template_scope_immutable_update
BEFORE UPDATE ON workflow_template_version_departments
FOR EACH ROW
BEGIN
    IF OLD.template_version_id <> NEW.template_version_id
       OR (SELECT status FROM workflow_template_versions WHERE id = OLD.template_version_id) <> 'DRAFT' THEN
        SIGNAL SQLSTATE '45000'
            SET MESSAGE_TEXT = 'published workflow template department scope is immutable';
    END IF;
END;

CREATE TRIGGER trg_template_scope_immutable_delete
BEFORE DELETE ON workflow_template_version_departments
FOR EACH ROW
BEGIN
    IF (SELECT status FROM workflow_template_versions WHERE id = OLD.template_version_id) <> 'DRAFT' THEN
        SIGNAL SQLSTATE '45000'
            SET MESSAGE_TEXT = 'published workflow template department scope is immutable';
    END IF;
END;
