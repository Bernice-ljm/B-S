#!/bin/sh
set -eu

fail() {
    echo "COURSEWORK_BUILD_BOUNDARY_FAIL: $*" >&2
    exit 1
}

check_input() {
    root=${1:-.}
    [ -d "$root/src" ] || fail "source root is missing: $root/src"

    matches=$(find "$root/src" -type f \( \
        -path '*/db/migration/V9__*.sql' -o \
        -name 'OrganizationManagementMigrationTests.java' \
    \) -print)
    if [ -n "$matches" ]; then
        printf '%s\n' "$matches" >&2
        fail "deferred V9 input entered the Docker build stage"
    fi

    echo "COURSEWORK_BUILD_BOUNDARY_INPUT_OK: deferred V9 SQL/test count=0"
}

check_jar() {
    target=${1:-target}
    [ -d "$target" ] || fail "Maven target directory is missing: $target"

    jars=$(find "$target" -maxdepth 1 -type f -name '*.jar' -print)
    jar_count=$(printf '%s\n' "$jars" | sed '/^$/d' | wc -l | tr -d ' ')
    [ "$jar_count" -eq 1 ] || fail "expected exactly one packaged JAR, found $jar_count"
    jar_file=$jars

    listing=$(mktemp)
    migrations=$(mktemp)
    expected=$(mktemp)
    trap 'rm -f "$listing" "$migrations" "$expected"' EXIT HUP INT TERM

    jar tf "$jar_file" > "$listing"
    awk '/(^|\/)db\/migration\/[^\/]+\.sql$/ { print }' "$listing" \
        | LC_ALL=C sort > "$migrations"

    cat > "$expected" <<'EOF'
BOOT-INF/classes/db/migration/V1__init_schema.sql
BOOT-INF/classes/db/migration/V2__align_application_approval_status.sql
BOOT-INF/classes/db/migration/V3__add_workflow_node_assignee_snapshots.sql
BOOT-INF/classes/db/migration/V4__complete_course_application_fields.sql
BOOT-INF/classes/db/migration/V5__add_workflow_snapshots.sql
BOOT-INF/classes/db/migration/V6__enforce_approval_log_relationships.sql
BOOT-INF/classes/db/migration/V7__protect_published_template_versions.sql
BOOT-INF/classes/db/migration/V8__add_identity_administration.sql
BOOT-INF/classes/db/migration/V10__add_bonus_workflow_delegation_reminder_ocr.sql
BOOT-INF/classes/db/migration/V11__add_hierarchical_identity_administration.sql
BOOT-INF/classes/db/migration/V12__add_organization_registration_scope.sql
EOF
    LC_ALL=C sort -o "$expected" "$expected"

    echo "COURSEWORK_BUILD_BOUNDARY_JAR_FILE: $jar_file"
    echo "COURSEWORK_BUILD_BOUNDARY_MIGRATIONS_BEGIN"
    cat "$migrations"
    echo "COURSEWORK_BUILD_BOUNDARY_MIGRATIONS_END"

    if ! cmp -s "$expected" "$migrations"; then
        diff -u "$expected" "$migrations" >&2 || true
        fail "packaged JAR Migration set is not exactly V1-V8 plus formal V10-V12"
    fi

    migration_count=$(wc -l < "$migrations" | tr -d ' ')
    echo "COURSEWORK_BUILD_BOUNDARY_JAR_OK: migration count=$migration_count; formal versions=V1-V8,V10-V12; V9 count=0"
}

case ${1:-} in
    input)
        check_input "${2:-.}"
        ;;
    jar)
        check_jar "${2:-target}"
        ;;
    *)
        fail "usage: $0 {input <source-root>|jar <target-directory>}"
        ;;
esac
