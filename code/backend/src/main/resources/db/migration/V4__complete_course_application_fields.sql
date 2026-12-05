-- Complete the course application fields without assigning fabricated meaning
-- to existing rows. All schema-shape checks run before the first persistent DDL.
CREATE TEMPORARY TABLE v4_schema_precheck (
    target_object_count BIGINT NOT NULL,
    legacy_value_violation_count BIGINT NOT NULL,
    parent_key_match_count BIGINT NOT NULL,
    parent_column_match_count BIGINT NOT NULL,
    CONSTRAINT ck_v4_target_objects_absent CHECK (target_object_count = 0),
    CONSTRAINT ck_v4_legacy_values_valid CHECK (legacy_value_violation_count = 0),
    CONSTRAINT ck_v4_parent_keys_present CHECK (parent_key_match_count = 6),
    CONSTRAINT ck_v4_parent_columns_match CHECK (parent_column_match_count = 8)
);

INSERT INTO v4_schema_precheck (
    target_object_count,
    legacy_value_violation_count,
    parent_key_match_count,
    parent_column_match_count
)
SELECT
    (
        SELECT COUNT(*)
        FROM information_schema.tables
        WHERE table_schema = DATABASE()
          AND table_name IN (
              'travel_companions',
              'workflow_template_version_departments',
              'application_field_attachments'
          )
    ) + (
        SELECT COUNT(*)
        FROM information_schema.columns
        WHERE table_schema = DATABASE()
          AND (
              (table_name = 'applications' AND column_name = 'remarks')
              OR (table_name = 'procurement_details'
                  AND column_name IN ('single_source', 'single_source_reason'))
              OR (table_name = 'procurement_quotes' AND column_name = 'purchase_url')
              OR (table_name = 'travel_details'
                  AND column_name IN ('transport_mode', 'transport_mode_note'))
              OR (table_name = 'item_receipts' AND column_name = 'receipt_no')
              OR (table_name = 'workflow_templates' AND column_name = 'description')
              OR (table_name = 'workflow_template_versions'
                  AND column_name = 'department_scope')
          )
    ) + (
        SELECT COUNT(*)
        FROM information_schema.table_constraints
        WHERE constraint_schema = DATABASE()
          AND constraint_name IN (
              'ck_procurement_single_source',
              'ck_quote_purchase_url',
              'ck_travel_transport',
              'ck_receipt_no',
              'ck_template_version_department_scope',
              'uk_template_version_id_scope',
              'ck_template_field_type_v4',
              'uk_travel_companion_sequence',
              'uk_travel_companion_user',
              'fk_travel_companion_travel',
              'fk_travel_companion_user',
              'ck_travel_companion_sequence',
              'ck_travel_companion_name',
              'ck_travel_companion_identity',
              'fk_version_department_scope',
              'fk_version_department_department',
              'ck_version_department_scope',
              'uk_field_attachment_sequence',
              'uk_application_field_attachment',
              'fk_field_attachment_value',
              'fk_field_attachment_bind',
              'ck_field_attachment_sequence'
          )
    ) + (
        SELECT COUNT(*)
        FROM information_schema.statistics
        WHERE table_schema = DATABASE()
          AND index_name IN (
              'uk_template_version_id_scope',
              'idx_version_department_department',
              'uk_travel_companion_sequence',
              'uk_travel_companion_user',
              'uk_field_attachment_sequence',
              'uk_application_field_attachment'
          )
    ),
    (
        SELECT COUNT(*)
        FROM template_fields
        WHERE data_type NOT IN (
            'TEXT', 'TEXTAREA', 'INTEGER', 'DECIMAL',
            'DATE', 'DATETIME', 'BOOLEAN', 'SELECT'
        )
    ),
    (
        SELECT COUNT(*)
        FROM (
            SELECT
                table_name,
                index_name,
                GROUP_CONCAT(column_name ORDER BY seq_in_index SEPARATOR ',') AS indexed_columns
            FROM information_schema.statistics
            WHERE table_schema = DATABASE()
              AND non_unique = 0
              AND table_name IN (
                  'travel_details',
                  'users',
                  'workflow_template_versions',
                  'departments',
                  'application_field_values',
                  'attachment_binds'
              )
            GROUP BY table_name, index_name
        ) AS parent_keys
        WHERE (table_name = 'travel_details' AND indexed_columns = 'application_id')
           OR (table_name = 'users' AND indexed_columns = 'id')
           OR (table_name = 'workflow_template_versions' AND indexed_columns = 'id')
           OR (table_name = 'departments' AND indexed_columns = 'id')
           OR (table_name = 'application_field_values'
               AND indexed_columns = 'application_id,template_field_id')
           OR (table_name = 'attachment_binds'
               AND indexed_columns = 'application_id,attachment_id')
    ),
    (
        SELECT COUNT(*)
        FROM information_schema.columns
        WHERE table_schema = DATABASE()
          AND data_type = 'bigint'
          AND (
              (table_name = 'travel_details' AND column_name = 'application_id')
              OR (table_name = 'users' AND column_name = 'id')
              OR (table_name = 'workflow_template_versions' AND column_name = 'id')
              OR (table_name = 'departments' AND column_name = 'id')
              OR (table_name = 'application_field_values'
                  AND column_name IN ('application_id', 'template_field_id'))
              OR (table_name = 'attachment_binds'
                  AND column_name IN ('application_id', 'attachment_id'))
          )
    );

DROP TEMPORARY TABLE v4_schema_precheck;

ALTER TABLE applications
    ADD COLUMN remarks VARCHAR(2000) NULL AFTER title;

ALTER TABLE procurement_details
    ADD COLUMN single_source BOOLEAN NULL AFTER chosen_quote_id,
    ADD COLUMN single_source_reason VARCHAR(1000) NULL AFTER single_source,
    ADD CONSTRAINT ck_procurement_single_source CHECK (
        (single_source IS NULL AND single_source_reason IS NULL)
        OR (single_source = FALSE AND single_source_reason IS NULL)
        OR (single_source = TRUE
            AND single_source_reason IS NOT NULL
            AND CHAR_LENGTH(TRIM(single_source_reason)) > 0)
    );

ALTER TABLE procurement_quotes
    ADD COLUMN purchase_url VARCHAR(2048) NULL AFTER selection_reason,
    ADD CONSTRAINT ck_quote_purchase_url CHECK (
        purchase_url IS NULL OR CHAR_LENGTH(TRIM(purchase_url)) > 0
    );

ALTER TABLE travel_details
    ADD COLUMN transport_mode VARCHAR(32) NULL AFTER duration_days,
    ADD COLUMN transport_mode_note VARCHAR(200) NULL AFTER transport_mode,
    ADD CONSTRAINT ck_travel_transport CHECK (
        (transport_mode IS NULL AND transport_mode_note IS NULL)
        OR (transport_mode IN ('AIR', 'RAIL', 'BUS', 'CAR')
            AND transport_mode_note IS NULL)
        OR (transport_mode = 'OTHER'
            AND transport_mode_note IS NOT NULL
            AND CHAR_LENGTH(TRIM(transport_mode_note)) > 0)
    );

ALTER TABLE item_receipts
    ADD COLUMN receipt_no VARCHAR(128) NULL AFTER reimbursement_id,
    ADD CONSTRAINT ck_receipt_no CHECK (
        receipt_no IS NULL OR CHAR_LENGTH(TRIM(receipt_no)) > 0
    );

ALTER TABLE workflow_templates
    ADD COLUMN description VARCHAR(1000) NULL AFTER name;

ALTER TABLE workflow_template_versions
    ADD COLUMN department_scope VARCHAR(24) NULL AFTER status,
    ADD CONSTRAINT ck_template_version_department_scope CHECK (
        department_scope IS NULL
        OR department_scope IN ('ALL_DEPARTMENTS', 'SELECTED_DEPARTMENTS')
    ),
    ADD CONSTRAINT uk_template_version_id_scope UNIQUE (id, department_scope);

CREATE TABLE workflow_template_version_departments (
    template_version_id BIGINT NOT NULL,
    department_id BIGINT NOT NULL,
    scope_type VARCHAR(24) NOT NULL,
    PRIMARY KEY (template_version_id, department_id),
    INDEX idx_version_department_department (department_id, template_version_id),
    CONSTRAINT fk_version_department_scope
        FOREIGN KEY (template_version_id, scope_type)
        REFERENCES workflow_template_versions (id, department_scope),
    CONSTRAINT fk_version_department_department
        FOREIGN KEY (department_id) REFERENCES departments (id),
    CONSTRAINT ck_version_department_scope CHECK (
        scope_type = 'SELECTED_DEPARTMENTS'
    )
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

ALTER TABLE template_fields
    ADD CONSTRAINT ck_template_field_type_v4 CHECK (
        data_type IN (
            'TEXT', 'TEXTAREA', 'INTEGER', 'DECIMAL',
            'DATE', 'DATETIME', 'BOOLEAN', 'SELECT', 'ATTACHMENT'
        )
    );

ALTER TABLE template_fields DROP CHECK ck_template_field_type;

CREATE TABLE travel_companions (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    travel_application_id BIGINT NOT NULL,
    sequence_no INT NOT NULL,
    companion_type VARCHAR(24) NOT NULL,
    companion_user_id BIGINT NULL,
    companion_name VARCHAR(120) NOT NULL,
    CONSTRAINT uk_travel_companion_sequence
        UNIQUE (travel_application_id, sequence_no),
    CONSTRAINT uk_travel_companion_user
        UNIQUE (travel_application_id, companion_user_id),
    CONSTRAINT fk_travel_companion_travel
        FOREIGN KEY (travel_application_id)
        REFERENCES travel_details (application_id) ON DELETE CASCADE,
    CONSTRAINT fk_travel_companion_user
        FOREIGN KEY (companion_user_id) REFERENCES users (id),
    CONSTRAINT ck_travel_companion_sequence CHECK (sequence_no > 0),
    CONSTRAINT ck_travel_companion_name CHECK (
        CHAR_LENGTH(TRIM(companion_name)) > 0
    ),
    CONSTRAINT ck_travel_companion_identity CHECK (
        (companion_type = 'SYSTEM_USER' AND companion_user_id IS NOT NULL)
        OR (companion_type = 'TEXT' AND companion_user_id IS NULL)
    )
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

CREATE TABLE application_field_attachments (
    application_id BIGINT NOT NULL,
    template_field_id BIGINT NOT NULL,
    attachment_id BIGINT NOT NULL,
    sequence_no INT NOT NULL,
    PRIMARY KEY (application_id, template_field_id, attachment_id),
    CONSTRAINT uk_field_attachment_sequence
        UNIQUE (application_id, template_field_id, sequence_no),
    CONSTRAINT uk_application_field_attachment
        UNIQUE (application_id, attachment_id),
    CONSTRAINT fk_field_attachment_value
        FOREIGN KEY (application_id, template_field_id)
        REFERENCES application_field_values (application_id, template_field_id)
        ON DELETE CASCADE,
    CONSTRAINT fk_field_attachment_bind
        FOREIGN KEY (application_id, attachment_id)
        REFERENCES attachment_binds (application_id, attachment_id)
        ON DELETE CASCADE,
    CONSTRAINT ck_field_attachment_sequence CHECK (sequence_no > 0)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;
