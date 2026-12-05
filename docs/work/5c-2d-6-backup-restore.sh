#!/usr/bin/env bash
set -Eeuo pipefail

repo=/mnt/d/Desktop/study/bs
expected_image=sha256:8c233bad33d520a7aae1c1e619c3a9775f4a1ba2d463d692fada04ec7f40be00
run_id="$(python3 -c 'import secrets; print(secrets.token_hex(5))')"
network="bs5c2d6-backup-net-$run_id"
source_name="bs5c2d6-backup-source-$run_id"
restore_name="bs5c2d6-backup-restore-$run_id"
migrator_name="bs5c2d6-backup-migrator-$run_id"
migrator_image="bs5c2d6-backup-migrator-$run_id"
database="bs5c2d6_backup_$run_id"
root_password="$(python3 -c 'import secrets; print(secrets.token_hex(20))')"
tmp_dir="$(mktemp -d "$repo/docs/work/.bs5c2d6-backup-XXXXXXXXXX")"
dump_file="$tmp_dir/backup.sql"

before_containers="$(docker ps -aq | sort)"
before_networks="$(docker network ls -q | sort)"
before_volumes="$(docker volume ls -q | sort)"
source_id=''
restore_id=''
migrator_id=''
network_id=''

cleanup() {
  local exit_code=$?
  trap - EXIT INT TERM
  [[ -n "$migrator_id" ]] && docker rm -f "$migrator_id" >/dev/null 2>&1 || true
  [[ -n "$source_id" ]] && docker rm -f "$source_id" >/dev/null 2>&1 || true
  [[ -n "$restore_id" ]] && docker rm -f "$restore_id" >/dev/null 2>&1 || true
  [[ -n "$network_id" ]] && docker network rm "$network_id" >/dev/null 2>&1 || true
  docker image rm "$migrator_image" >/dev/null 2>&1 || true
  if [[ "$tmp_dir" == "$repo"/docs/work/.bs5c2d6-backup-* ]]; then
    rm -rf -- "$tmp_dir"
  fi
  unset root_password

  after_containers="$(docker ps -aq | sort)"
  after_networks="$(docker network ls -q | sort)"
  after_volumes="$(docker volume ls -q | sort)"
  [[ "$after_containers" == "$before_containers" ]] && echo BACKUP_EXISTING_CONTAINERS_UNCHANGED=YES || echo BACKUP_EXISTING_CONTAINERS_UNCHANGED=NO
  [[ "$after_networks" == "$before_networks" ]] && echo BACKUP_EXISTING_NETWORKS_UNCHANGED=YES || echo BACKUP_EXISTING_NETWORKS_UNCHANGED=NO
  [[ "$after_volumes" == "$before_volumes" ]] && echo BACKUP_EXISTING_VOLUMES_UNCHANGED=YES || echo BACKUP_EXISTING_VOLUMES_UNCHANGED=NO
  echo BACKUP_TEMP_DUMP_REMOVED="$([[ ! -e "$dump_file" ]] && echo YES || echo NO)"
  echo BACKUP_RESTORE_EXIT_CODE="$exit_code"
  exit "$exit_code"
}
trap cleanup EXIT INT TERM

wait_for_mysql() {
  local container_id=$1
  for _ in $(seq 1 90); do
    if docker exec "$container_id" sh -c 'MYSQL_PWD="$MYSQL_ROOT_PASSWORD" mysql --batch --skip-column-names -uroot -e "SELECT 1"' >/dev/null 2>&1; then
      return 0
    fi
    sleep 2
  done
  return 1
}

db_query() {
  local container_id=$1
  local sql=$2
  docker exec -i "$container_id" sh -c 'MYSQL_PWD="$MYSQL_ROOT_PASSWORD" mysql --batch --skip-column-names -uroot' <<<"$sql"
}

[[ "$(docker image inspect mysql:8.4.13 --format '{{.Id}}')" == "$expected_image" ]]
network_id="$(docker network create --internal "$network")"
mysql_common=(--network "$network" --restart no --tmpfs /var/lib/mysql:rw,noexec,nosuid,size=1g)
mysql_command=(mysql:8.4.13 --character-set-server=utf8mb4 --collation-server=utf8mb4_0900_ai_ci --default-time-zone=+08:00 --skip-log-bin)
source_id="$(docker run -d --name "$source_name" "${mysql_common[@]}" -e MYSQL_ROOT_PASSWORD="$root_password" -e MYSQL_DATABASE="$database" "${mysql_command[@]}")"
restore_id="$(docker run -d --name "$restore_name" "${mysql_common[@]}" -e MYSQL_ROOT_PASSWORD="$root_password" "${mysql_command[@]}")"
wait_for_mysql "$source_id"
wait_for_mysql "$restore_id"

for container_id in "$source_id" "$restore_id"; do
  [[ "$(docker inspect "$container_id" --format '{{.Image}}')" == "$expected_image" ]]
  [[ "$(docker inspect "$container_id" --format '{{len .Mounts}}')" == 0 ]]
  [[ "$(docker inspect "$container_id" --format '{{json .HostConfig.Tmpfs}}')" == *'/var/lib/mysql'* ]]
  [[ "$(docker inspect "$container_id" --format '{{json .NetworkSettings.Ports}}')" == *'null'* ]]
  [[ "$(docker inspect "$container_id" --format '{{range $k, $v := .NetworkSettings.Networks}}{{$k}}{{end}}')" == "$network" ]]
done
echo BACKUP_RUNTIME_ISOLATION=PASS

DOCKER_BUILDKIT=0 docker build -q -t "$migrator_image" -f "$repo/code/backend/Dockerfile" "$repo/code/backend" >/dev/null
migrator_env=(-e DB_USERNAME=root -e DB_PASSWORD="$root_password" -e SPRING_MAIN_WEB_APPLICATION_TYPE=none -e APP_PERSISTENCE_ENABLED=false -e APP_MIGRATION_ONLY=true)
migrator_id="$(docker create --name "$migrator_name" --network "$network" --restart no -e DB_URL="jdbc:mysql://$source_name:3306/$database?useUnicode=true&characterEncoding=UTF-8&connectionTimeZone=Asia/Shanghai&forceConnectionTimeZoneToSession=true&useSSL=false&allowPublicKeyRetrieval=true" "${migrator_env[@]}" "$migrator_image")"
docker start "$migrator_id" >/dev/null
[[ "$(docker wait "$migrator_id")" == 0 ]]
echo BACKUP_SOURCE_MIGRATION=V1_V7_PASS

db_query "$source_id" "USE $database;
INSERT INTO departments (id, department_code, name, status) VALUES (900001, 'BACKUP_TEST', 'Backup Test', 'ACTIVE');
INSERT INTO users (id, username, password_hash, full_name, email, status, department_id)
VALUES (900001, 'backup.user', 'not-a-login-credential', 'Backup User', 'backup@example.invalid', 'ACTIVE', 900001);
INSERT INTO applications (id, application_no, application_type, applicant_id, department_id, title,
                          total_amount_minor, status, remarks)
VALUES (900001, 'BACKUP-RESTORE-001', 'PROCUREMENT', 900001, 900001, 'Backup restore evidence', 12000, 'DRAFT',
        'isolated representative data');
INSERT INTO procurement_details (application_id, reason, expected_date, budget_minor, single_source)
VALUES (900001, 'backup restore rehearsal', '2027-01-15', 12000, FALSE);
INSERT INTO procurement_items (id, procurement_id, item_name, quantity, unit, unit_price_minor,
                               line_total_minor, sequence_no)
VALUES (900001, 900001, 'Test item A', 1, 'piece', 5000, 5000, 1),
       (900002, 900001, 'Test item B', 1, 'piece', 7000, 7000, 2);
INSERT INTO procurement_quotes (id, procurement_id, supplier_name, quote_total_minor, quoted_at,
                                is_selected, selection_reason)
VALUES (900001, 900001, 'Supplier A', 12000, '2026-12-05', TRUE, 'lowest valid quote'),
       (900002, 900001, 'Supplier B', 12500, '2026-12-05', FALSE, NULL);
UPDATE procurement_details SET chosen_quote_id=900001 WHERE application_id=900001;"

docker exec "$source_id" sh -c 'MYSQL_PWD="$MYSQL_ROOT_PASSWORD" mysqldump --single-transaction --routines --triggers --events --hex-blob --set-gtid-purged=OFF --no-tablespaces -uroot --databases "$MYSQL_DATABASE"' >"$dump_file"
[[ -s "$dump_file" ]]
dump_size="$(stat -c %s "$dump_file")"
dump_sha256="$(sha256sum "$dump_file" | cut -d' ' -f1)"
echo BACKUP_DUMP_SIZE_BYTES="$dump_size"
echo BACKUP_DUMP_SHA256="$dump_sha256"

docker exec -i "$restore_id" sh -c 'MYSQL_PWD="$MYSQL_ROOT_PASSWORD" mysql -uroot' <"$dump_file"
source_uuid="$(db_query "$source_id" 'SELECT @@server_uuid;')"
restore_uuid="$(db_query "$restore_id" 'SELECT @@server_uuid;')"
[[ "$source_uuid" != "$restore_uuid" ]]

metadata_sql="SELECT CONCAT(
  (SELECT COUNT(*) FROM information_schema.tables WHERE table_schema='$database'), ':',
  (SELECT COUNT(*) FROM information_schema.triggers WHERE trigger_schema='$database'), ':',
  (SELECT COUNT(*) FROM information_schema.table_constraints WHERE table_schema='$database'), ':',
  (SELECT COUNT(*) FROM $database.flyway_schema_history WHERE success=1), ':',
  (SELECT MAX(CAST(version AS UNSIGNED)) FROM $database.flyway_schema_history WHERE success=1)
);"
source_metadata="$(db_query "$source_id" "$metadata_sql")"
restore_metadata="$(db_query "$restore_id" "$metadata_sql")"
[[ "$source_metadata" == "$restore_metadata" && "$restore_metadata" == *':7:7' ]]

row_sql="SELECT CONCAT(
  (SELECT COUNT(*) FROM $database.departments WHERE id=900001), ':',
  (SELECT COUNT(*) FROM $database.users WHERE id=900001), ':',
  (SELECT COUNT(*) FROM $database.applications WHERE id=900001), ':',
  (SELECT COUNT(*) FROM $database.procurement_items WHERE procurement_id=900001), ':',
  (SELECT COUNT(*) FROM $database.procurement_quotes WHERE procurement_id=900001), ':',
  (SELECT total_amount_minor FROM $database.applications WHERE application_no='BACKUP-RESTORE-001')
);"
source_rows="$(db_query "$source_id" "$row_sql")"
restore_rows="$(db_query "$restore_id" "$row_sql")"
[[ "$source_rows" == '1:1:1:2:2:12000' && "$restore_rows" == "$source_rows" ]]

checksum_sql="CHECKSUM TABLE $database.departments, $database.users, $database.applications,
  $database.procurement_details, $database.procurement_items, $database.procurement_quotes;"
source_checksums="$(db_query "$source_id" "$checksum_sql" | sort)"
restore_checksums="$(db_query "$restore_id" "$checksum_sql" | sort)"
[[ "$source_checksums" == "$restore_checksums" ]]

set +e
db_query "$restore_id" "INSERT INTO $database.applications
  (application_no, application_type, applicant_id, department_id, title, total_amount_minor, status)
  VALUES ('BAD-FK', 'PROCUREMENT', 999999, 900001, 'must fail', 1, 'DRAFT');" >/dev/null 2>&1
fk_exit=$?
db_query "$restore_id" "INSERT INTO $database.applications
  (application_no, application_type, applicant_id, department_id, title, total_amount_minor, status)
  VALUES ('BAD-CHECK', 'PROCUREMENT', 900001, 900001, 'must fail', -1, 'DRAFT');" >/dev/null 2>&1
check_exit=$?
db_query "$restore_id" "INSERT INTO $database.applications
  (application_no, application_type, applicant_id, department_id, title, total_amount_minor, status)
  VALUES ('BACKUP-RESTORE-001', 'PROCUREMENT', 900001, 900001, 'must fail', 1, 'DRAFT');" >/dev/null 2>&1
unique_exit=$?
set -e
[[ "$fk_exit" -ne 0 && "$check_exit" -ne 0 && "$unique_exit" -ne 0 ]]

echo BACKUP_SOURCE_SERVER_UUID="$source_uuid"
echo BACKUP_RESTORE_SERVER_UUID="$restore_uuid"
echo BACKUP_METADATA="$restore_metadata"
echo BACKUP_REPRESENTATIVE_ROWS="$restore_rows"
echo BACKUP_CHECKSUMS=PASS
echo BACKUP_CONSTRAINT_NEGATIVE_PROBES=PASS
echo BACKUP_RESTORE=PASS
