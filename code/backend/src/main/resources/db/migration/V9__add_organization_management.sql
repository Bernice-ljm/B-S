-- Organization management schema introduced by 6A-1C.
-- All persistent DDL is deliberately placed after the connection-scoped preflight.

CREATE TEMPORARY TABLE v9_preflight_failures (
    failure_key VARCHAR(255) NOT NULL,
    PRIMARY KEY (failure_key)
) ENGINE = InnoDB;

CREATE TEMPORARY TABLE v9_preflight_assertions (
    failure_key VARCHAR(255) NOT NULL,
    PRIMARY KEY (failure_key)
) ENGINE = InnoDB;

-- Verify the V1-V8 base shape and reject every pre-existing V9 object. Repeating
-- the insert into the assertion table intentionally raises a duplicate-key error
-- whose key contains the anomaly category and object identifier.
INSERT INTO v9_preflight_failures (failure_key)
SELECT 'BASE_SCHEMA_MISSING:departments.id:bigint'
WHERE NOT EXISTS (
    SELECT 1 FROM information_schema.columns
    WHERE table_schema = DATABASE() AND table_name = 'departments'
      AND column_name = 'id' AND column_type = 'bigint' AND is_nullable = 'NO'
)
UNION ALL
SELECT 'BASE_SCHEMA_MISSING:departments.parent_id:bigint-nullable'
WHERE NOT EXISTS (
    SELECT 1 FROM information_schema.columns
    WHERE table_schema = DATABASE() AND table_name = 'departments'
      AND column_name = 'parent_id' AND column_type = 'bigint' AND is_nullable = 'YES'
)
UNION ALL
SELECT 'BASE_SCHEMA_MISSING:users.id:bigint'
WHERE NOT EXISTS (
    SELECT 1 FROM information_schema.columns
    WHERE table_schema = DATABASE() AND table_name = 'users'
      AND column_name = 'id' AND column_type = 'bigint' AND is_nullable = 'NO'
)
UNION ALL
SELECT 'BASE_SCHEMA_MISSING:users.authorization_version:bigint'
WHERE NOT EXISTS (
    SELECT 1 FROM information_schema.columns
    WHERE table_schema = DATABASE() AND table_name = 'users'
      AND column_name = 'authorization_version' AND column_type = 'bigint' AND is_nullable = 'NO'
)
UNION ALL
SELECT 'BASE_SCHEMA_MISSING:approval_positions.id:bigint'
WHERE NOT EXISTS (
    SELECT 1 FROM information_schema.columns
    WHERE table_schema = DATABASE() AND table_name = 'approval_positions'
      AND column_name = 'id' AND column_type = 'bigint' AND is_nullable = 'NO'
)
UNION ALL
SELECT 'BASE_SCHEMA_MISSING:approval_positions.department_id:bigint'
WHERE NOT EXISTS (
    SELECT 1 FROM information_schema.columns
    WHERE table_schema = DATABASE() AND table_name = 'approval_positions'
      AND column_name = 'department_id' AND column_type = 'bigint' AND is_nullable = 'NO'
)
UNION ALL
SELECT 'BASE_SCHEMA_MISSING:approval_positions.duty_key:varchar(64)'
WHERE NOT EXISTS (
    SELECT 1 FROM information_schema.columns
    WHERE table_schema = DATABASE() AND table_name = 'approval_positions'
      AND column_name = 'duty_key' AND column_type = 'varchar(64)' AND is_nullable = 'NO'
)
UNION ALL
SELECT 'BASE_SCHEMA_MISSING:approval_positions.effective_from:datetime(3)'
WHERE NOT EXISTS (
    SELECT 1 FROM information_schema.columns
    WHERE table_schema = DATABASE() AND table_name = 'approval_positions'
      AND column_name = 'effective_from' AND column_type = 'datetime(3)' AND is_nullable = 'NO'
)
UNION ALL
SELECT 'BASE_SCHEMA_MISSING:approval_positions.effective_to:datetime(3)-nullable'
WHERE NOT EXISTS (
    SELECT 1 FROM information_schema.columns
    WHERE table_schema = DATABASE() AND table_name = 'approval_positions'
      AND column_name = 'effective_to' AND column_type = 'datetime(3)' AND is_nullable = 'YES'
)
UNION ALL
SELECT 'BASE_SCHEMA_MISSING:approval_positions.status:varchar(16)'
WHERE NOT EXISTS (
    SELECT 1 FROM information_schema.columns
    WHERE table_schema = DATABASE() AND table_name = 'approval_positions'
      AND column_name = 'status' AND column_type = 'varchar(16)' AND is_nullable = 'NO'
)
UNION ALL
SELECT 'BASE_SCHEMA_MISSING:fk_department_parent'
WHERE NOT EXISTS (
    SELECT 1 FROM information_schema.referential_constraints
    WHERE constraint_schema = DATABASE() AND constraint_name = 'fk_department_parent'
      AND table_name = 'departments' AND referenced_table_name = 'departments'
)
UNION ALL
SELECT 'BASE_SCHEMA_MISSING:fk_position_department'
WHERE NOT EXISTS (
    SELECT 1 FROM information_schema.referential_constraints
    WHERE constraint_schema = DATABASE() AND constraint_name = 'fk_position_department'
      AND table_name = 'approval_positions' AND referenced_table_name = 'departments'
)
UNION ALL
SELECT CONCAT('V9_OBJECT_ALREADY_EXISTS:table=', table_name)
FROM information_schema.tables
WHERE table_schema = DATABASE()
  AND table_name IN ('organization_command_locks', 'job_positions', 'user_job_assignments')
UNION ALL
SELECT CONCAT('V9_OBJECT_ALREADY_EXISTS:column=', table_name, '.', column_name)
FROM information_schema.columns
WHERE table_schema = DATABASE()
  AND ((table_name = 'departments' AND column_name = 'row_version')
    OR (table_name = 'users' AND column_name = 'organization_version'))
UNION ALL
SELECT CONCAT('V9_OBJECT_ALREADY_EXISTS:constraint=', constraint_name)
FROM information_schema.table_constraints
WHERE constraint_schema = DATABASE()
  AND constraint_name IN (
      'ck_departments_row_version',
      'ck_department_not_self_parent',
      'ck_users_organization_version',
      'uk_job_position_code',
      'uk_job_position_department_name',
      'fk_job_position_department',
      'ck_job_position_status',
      'ck_job_position_row_version',
      'uk_user_job_active_primary',
      'uk_user_job_assignment_start',
      'fk_user_job_assignment_user',
      'fk_user_job_assignment_position',
      'fk_user_job_assignment_assigner',
      'fk_user_job_assignment_ender',
      'ck_user_job_assignment_type',
      'ck_user_job_assignment_end'
  );

-- Detect schema drift that a Flyway checksum cannot see. These checks describe
-- only V9's direct dependencies; they do not attempt to repair a drifted schema.
INSERT INTO v9_preflight_failures (failure_key)
SELECT CONCAT('BASE_SCHEMA_DRIFT:table=', expected.table_name, ';engine_or_collation')
FROM (
    SELECT 'departments' AS table_name
    UNION ALL SELECT 'users'
    UNION ALL SELECT 'approval_positions'
) expected
LEFT JOIN information_schema.tables actual
  ON actual.table_schema = DATABASE() AND actual.table_name = expected.table_name
WHERE actual.table_name IS NULL
   OR actual.engine <> 'InnoDB'
   OR actual.table_collation <> 'utf8mb4_0900_ai_ci'
UNION ALL
SELECT CONCAT('BASE_SCHEMA_DRIFT:primary_key=', expected.table_name, '.', expected.column_name)
FROM (
    SELECT 'departments' AS table_name, 'id' AS column_name
    UNION ALL SELECT 'users', 'id'
    UNION ALL SELECT 'approval_positions', 'id'
) expected
WHERE NOT EXISTS (
    SELECT 1
    FROM information_schema.key_column_usage actual
    WHERE actual.constraint_schema = DATABASE()
      AND actual.table_name = expected.table_name
      AND actual.constraint_name = 'PRIMARY'
      AND actual.column_name = expected.column_name
      AND actual.ordinal_position = 1
)
UNION ALL
SELECT CONCAT('BASE_SCHEMA_DRIFT:foreign_key=', expected.constraint_name)
FROM (
    SELECT 'fk_department_parent' AS constraint_name, 'departments' AS table_name,
           'parent_id' AS column_name, 'departments' AS referenced_table_name, 'id' AS referenced_column_name
    UNION ALL
    SELECT 'fk_position_department', 'approval_positions', 'department_id', 'departments', 'id'
) expected
WHERE NOT EXISTS (
    SELECT 1
    FROM information_schema.key_column_usage actual
    WHERE actual.constraint_schema = DATABASE()
      AND actual.constraint_name = expected.constraint_name
      AND actual.table_name = expected.table_name
      AND actual.column_name = expected.column_name
      AND actual.referenced_table_name = expected.referenced_table_name
      AND actual.referenced_column_name = expected.referenced_column_name
      AND actual.ordinal_position = 1
)
UNION ALL
SELECT 'BASE_SCHEMA_DRIFT:index=approval_positions.idx_position_resolution'
WHERE NOT EXISTS (
    SELECT 1 FROM information_schema.statistics
    WHERE table_schema = DATABASE() AND table_name = 'approval_positions'
      AND index_name = 'idx_position_resolution'
      AND non_unique = 1
    GROUP BY table_schema, table_name, index_name
    HAVING GROUP_CONCAT(column_name ORDER BY seq_in_index SEPARATOR ',') =
           'department_id,duty_key,status,effective_from,effective_to'
)
UNION ALL
SELECT CONCAT('BASE_SCHEMA_DRIFT:check=', expected.constraint_name)
FROM (
    SELECT 'ck_department_status' AS constraint_name
    UNION ALL SELECT 'ck_user_status'
    UNION ALL SELECT 'ck_active_user_department'
    UNION ALL SELECT 'ck_users_authorization_version'
    UNION ALL SELECT 'ck_position_status'
    UNION ALL SELECT 'ck_position_period'
) expected
WHERE NOT EXISTS (
    SELECT 1 FROM information_schema.table_constraints actual
    WHERE actual.constraint_schema = DATABASE()
      AND actual.constraint_type = 'CHECK'
      AND actual.constraint_name = expected.constraint_name
);

INSERT INTO v9_preflight_assertions (failure_key)
SELECT failure_key FROM v9_preflight_failures ORDER BY failure_key;
INSERT INTO v9_preflight_assertions (failure_key)
SELECT failure_key FROM v9_preflight_failures ORDER BY failure_key;
DELETE FROM v9_preflight_assertions;
DELETE FROM v9_preflight_failures;

-- Flyway validates resource checksums before executing this file. This SQL also
-- verifies that the database history presented to V9 is exactly successful V1-V8.
INSERT INTO v9_preflight_failures (failure_key)
SELECT CONCAT(
    'FLYWAY_HISTORY_INVALID:expected=1..8;actual=',
    COALESCE(LEFT(GROUP_CONCAT(COALESCE(version, 'NULL') ORDER BY installed_rank SEPARATOR ','), 180), 'EMPTY')
)
FROM flyway_schema_history
HAVING COUNT(*) <> 8
    OR SUM(CASE WHEN success = 1 AND version IN ('1','2','3','4','5','6','7','8') THEN 1 ELSE 0 END) <> 8
    OR SUM(CASE WHEN type = 'SQL' AND checksum IS NOT NULL THEN 1 ELSE 0 END) <> 8
    OR COUNT(DISTINCT version) <> 8;

INSERT INTO v9_preflight_assertions (failure_key)
SELECT failure_key FROM v9_preflight_failures ORDER BY failure_key;
INSERT INTO v9_preflight_assertions (failure_key)
SELECT failure_key FROM v9_preflight_failures ORDER BY failure_key;
DELETE FROM v9_preflight_assertions;
DELETE FROM v9_preflight_failures;

-- Direct self-parent and missing-parent records are reported separately from
-- multi-node cycles so the first failing key is actionable.
INSERT INTO v9_preflight_failures (failure_key)
SELECT CONCAT('DEPARTMENT_SELF_PARENT:id=', id)
FROM departments
WHERE parent_id = id
UNION ALL
SELECT CONCAT('DEPARTMENT_ORPHAN:id=', child.id, ';parent=', child.parent_id)
FROM departments child
LEFT JOIN departments parent ON parent.id = child.parent_id
WHERE child.parent_id IS NOT NULL AND parent.id IS NULL;

INSERT INTO v9_preflight_assertions (failure_key)
SELECT failure_key FROM v9_preflight_failures ORDER BY failure_key;
INSERT INTO v9_preflight_assertions (failure_key)
SELECT failure_key FROM v9_preflight_failures ORDER BY failure_key;
DELETE FROM v9_preflight_assertions;
DELETE FROM v9_preflight_failures;

INSERT INTO v9_preflight_failures (failure_key)
WITH RECURSIVE department_walk AS (
    SELECT
        id AS start_id,
        id AS current_id,
        parent_id,
        JSON_ARRAY(id) AS visited_ids,
        0 AS cycle_found,
        0 AS path_depth
    FROM departments

    UNION ALL

    SELECT
        walk.start_id,
        parent.id AS current_id,
        parent.parent_id,
        JSON_ARRAY_APPEND(walk.visited_ids, '$', parent.id),
        JSON_CONTAINS(walk.visited_ids, JSON_ARRAY(parent.id)),
        walk.path_depth + 1
    FROM department_walk walk
    JOIN departments parent ON parent.id = walk.parent_id
    WHERE walk.parent_id IS NOT NULL
      AND walk.cycle_found = 0
      AND walk.path_depth < 900
)
SELECT DISTINCT CONCAT(
    'DEPARTMENT_CYCLE:start=', start_id,
    ';repeat=', current_id
)
FROM department_walk
WHERE cycle_found = 1
UNION ALL
SELECT DISTINCT CONCAT(
    'DEPARTMENT_DEPTH_LIMIT:start=', start_id,
    ';current=', current_id,
    ';limit=900'
)
FROM department_walk
WHERE cycle_found = 0
  AND path_depth = 900
  AND parent_id IS NOT NULL;

INSERT INTO v9_preflight_assertions (failure_key)
SELECT failure_key FROM v9_preflight_failures ORDER BY failure_key;
INSERT INTO v9_preflight_assertions (failure_key)
SELECT failure_key FROM v9_preflight_failures ORDER BY failure_key;
DELETE FROM v9_preflight_assertions;
DELETE FROM v9_preflight_failures;

-- ACTIVE approval-position intervals are half-open: [effective_from,effective_to).
INSERT INTO v9_preflight_failures (failure_key)
SELECT CONCAT(
    'ACTIVE_APPROVAL_POSITION_OVERLAP:department=', first_position.department_id,
    ';duty=', first_position.duty_key,
    ';ids=', first_position.id, ',', second_position.id
)
FROM approval_positions first_position
JOIN approval_positions second_position
  ON second_position.id > first_position.id
 AND second_position.department_id = first_position.department_id
 AND second_position.duty_key = first_position.duty_key
WHERE first_position.status = 'ACTIVE'
  AND second_position.status = 'ACTIVE'
  AND first_position.effective_from < COALESCE(second_position.effective_to, '9999-12-31 23:59:59.999')
  AND second_position.effective_from < COALESCE(first_position.effective_to, '9999-12-31 23:59:59.999');

INSERT INTO v9_preflight_assertions (failure_key)
SELECT failure_key FROM v9_preflight_failures ORDER BY failure_key;
INSERT INTO v9_preflight_assertions (failure_key)
SELECT failure_key FROM v9_preflight_failures ORDER BY failure_key;

DROP TEMPORARY TABLE v9_preflight_assertions;
DROP TEMPORARY TABLE v9_preflight_failures;

ALTER TABLE departments
    ADD COLUMN row_version BIGINT NOT NULL DEFAULT 0 AFTER status,
    ADD CONSTRAINT ck_departments_row_version CHECK (row_version >= 0),
    ADD CONSTRAINT ck_department_not_self_parent CHECK (parent_id IS NULL OR parent_id <> id);

ALTER TABLE users
    ADD COLUMN organization_version BIGINT NOT NULL DEFAULT 0 AFTER authorization_version,
    ADD CONSTRAINT ck_users_organization_version CHECK (organization_version >= 0);

CREATE TABLE organization_command_locks (
    lock_key VARCHAR(64) PRIMARY KEY
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

INSERT INTO organization_command_locks (lock_key)
VALUES ('DEPARTMENT_HIERARCHY');

CREATE TABLE job_positions (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    position_code VARCHAR(64) NOT NULL,
    department_id BIGINT NOT NULL,
    name VARCHAR(100) NOT NULL,
    status VARCHAR(16) NOT NULL DEFAULT 'ACTIVE',
    row_version BIGINT NOT NULL DEFAULT 0,
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    CONSTRAINT uk_job_position_code UNIQUE (position_code),
    CONSTRAINT uk_job_position_department_name UNIQUE (department_id, name),
    INDEX idx_job_position_department_status_name (department_id, status, name),
    CONSTRAINT fk_job_position_department FOREIGN KEY (department_id) REFERENCES departments (id)
        ON UPDATE RESTRICT ON DELETE RESTRICT,
    CONSTRAINT ck_job_position_status CHECK (status IN ('ACTIVE', 'DISABLED')),
    CONSTRAINT ck_job_position_row_version CHECK (row_version >= 0)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

CREATE TABLE user_job_assignments (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    user_id BIGINT NOT NULL,
    position_id BIGINT NOT NULL,
    assignment_type VARCHAR(16) NOT NULL DEFAULT 'PRIMARY',
    assigned_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    ended_at DATETIME(3) NULL,
    assigned_by BIGINT NOT NULL,
    ended_by BIGINT NULL,
    active_primary_user_id BIGINT GENERATED ALWAYS AS (
        CASE WHEN ended_at IS NULL THEN user_id ELSE NULL END
    ) STORED,
    CONSTRAINT uk_user_job_active_primary UNIQUE (active_primary_user_id),
    CONSTRAINT uk_user_job_assignment_start UNIQUE (position_id, user_id, assigned_at),
    INDEX idx_user_job_position_end (position_id, ended_at),
    INDEX idx_user_job_user_end (user_id, ended_at),
    CONSTRAINT fk_user_job_assignment_user FOREIGN KEY (user_id) REFERENCES users (id)
        ON UPDATE RESTRICT ON DELETE RESTRICT,
    CONSTRAINT fk_user_job_assignment_position FOREIGN KEY (position_id) REFERENCES job_positions (id)
        ON UPDATE RESTRICT ON DELETE RESTRICT,
    CONSTRAINT fk_user_job_assignment_assigner FOREIGN KEY (assigned_by) REFERENCES users (id)
        ON UPDATE RESTRICT ON DELETE RESTRICT,
    CONSTRAINT fk_user_job_assignment_ender FOREIGN KEY (ended_by) REFERENCES users (id)
        ON UPDATE RESTRICT ON DELETE RESTRICT,
    CONSTRAINT ck_user_job_assignment_type CHECK (assignment_type = 'PRIMARY'),
    CONSTRAINT ck_user_job_assignment_end CHECK (
        (ended_at IS NULL AND ended_by IS NULL)
        OR (ended_at IS NOT NULL AND ended_by IS NOT NULL AND ended_at > assigned_at)
    )
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;
