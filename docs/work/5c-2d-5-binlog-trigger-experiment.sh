#!/usr/bin/env bash
set -Eeuo pipefail

repo=/mnt/d/Desktop/study/bs
evidence="$repo/docs/work/5c-2d-5-evidence/binlog-experiment.log"
expected_image=sha256:8c233bad33d520a7aae1c1e619c3a9775f4a1ba2d463d692fada04ec7f40be00
run_id="$(python3 -c 'import secrets; print(secrets.token_hex(5))')"
network="bs5c2d5-binlog-net-$run_id"
mysql_name="bs5c2d5-binlog-mysql-$run_id"
migrator_name="bs5c2d5-binlog-migrator-$run_id"
migrator_image="bs5c2d5-binlog-migrator-$run_id"
database="bs5c2d5_binlog_$run_id"
root_password="$(python3 -c 'import secrets; print(secrets.token_hex(20))')"
migration_password="$(python3 -c 'import secrets; print(secrets.token_hex(20))')"
before_containers="$(docker ps -aq | sort)"
before_networks="$(docker network ls -q | sort)"
before_volumes="$(docker volume ls -q | sort)"
mysql_id=''
migrator_id=''
network_id=''

cleanup() {
  local exit_code=$?
  trap - EXIT INT TERM
  [[ -n "$migrator_id" ]] && docker rm -f "$migrator_id" >/dev/null 2>&1 || true
  [[ -n "$mysql_id" ]] && docker rm -f "$mysql_id" >/dev/null 2>&1 || true
  [[ -n "$network_id" ]] && docker network rm "$network_id" >/dev/null 2>&1 || true
  docker image rm "$migrator_image" >/dev/null 2>&1 || true
  unset root_password migration_password
  after_containers="$(docker ps -aq | sort)"
  after_networks="$(docker network ls -q | sort)"
  after_volumes="$(docker volume ls -q | sort)"
  [[ "$after_containers" == "$before_containers" ]] && echo BINLOG_EXISTING_CONTAINERS_UNCHANGED=YES || echo BINLOG_EXISTING_CONTAINERS_UNCHANGED=NO
  [[ "$after_networks" == "$before_networks" ]] && echo BINLOG_EXISTING_NETWORKS_UNCHANGED=YES || echo BINLOG_EXISTING_NETWORKS_UNCHANGED=NO
  [[ "$after_volumes" == "$before_volumes" ]] && echo BINLOG_EXISTING_VOLUMES_UNCHANGED=YES || echo BINLOG_EXISTING_VOLUMES_UNCHANGED=NO
  echo BINLOG_EXPERIMENT_EXIT_CODE="$exit_code"
  exit "$exit_code"
}
trap cleanup EXIT INT TERM

[[ "$(docker image inspect mysql:8.4.13 --format '{{.Id}}')" == "$expected_image" ]]
network_id="$(docker network create --internal "$network")"
mysql_id="$(docker run -d --name "$mysql_name" --network "$network" --restart no \
  --tmpfs /var/lib/mysql:rw,noexec,nosuid,size=1g \
  -e MYSQL_ROOT_PASSWORD="$root_password" \
  mysql:8.4.13 --character-set-server=utf8mb4 --collation-server=utf8mb4_0900_ai_ci \
  --default-time-zone=+08:00 --log-bin=mysql-bin --server-id=1)"

for _ in $(seq 1 90); do
  if docker exec "$mysql_id" sh -c 'MYSQL_PWD="$MYSQL_ROOT_PASSWORD" mysql --batch --skip-column-names -uroot -e "SELECT 1"' >/dev/null 2>&1; then
    break
  fi
  sleep 2
done
docker exec "$mysql_id" sh -c 'MYSQL_PWD="$MYSQL_ROOT_PASSWORD" mysql --batch --skip-column-names -uroot -e "SELECT 1"' >/dev/null

docker exec -i "$mysql_id" sh -c 'MYSQL_PWD="$MYSQL_ROOT_PASSWORD" mysql -uroot' <<SQL
CREATE DATABASE $database CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
CREATE USER 'approval_migrator'@'%' IDENTIFIED BY '$migration_password';
GRANT SELECT, INSERT, UPDATE, DELETE, CREATE, DROP, ALTER, INDEX, REFERENCES,
      CREATE TEMPORARY TABLES, TRIGGER ON $database.* TO 'approval_migrator'@'%';
SQL

DOCKER_BUILDKIT=0 docker build -q -t "$migrator_image" -f "$repo/code/backend/Dockerfile" "$repo/code/backend" >/dev/null
migrator_id="$(docker create --name "$migrator_name" --network "$network" --restart no \
  -e DB_URL="jdbc:mysql://$mysql_name:3306/$database?useUnicode=true&characterEncoding=UTF-8&connectionTimeZone=Asia/Shanghai&forceConnectionTimeZoneToSession=true&useSSL=false&allowPublicKeyRetrieval=true" \
  -e DB_USERNAME=approval_migrator -e DB_PASSWORD="$migration_password" \
  -e SPRING_MAIN_WEB_APPLICATION_TYPE=none -e APP_PERSISTENCE_ENABLED=false \
  -e APP_MIGRATION_ONLY=true "$migrator_image")"
docker start "$migrator_id" >/dev/null
set +e
docker wait "$migrator_id" >/tmp/bs5c2d5-binlog-exit-$run_id
migrator_exit="$(cat /tmp/bs5c2d5-binlog-exit-$run_id)"
docker logs "$migrator_id" 2>&1 | tee "$evidence"
set -e
rm -f "/tmp/bs5c2d5-binlog-exit-$run_id"

db_query() {
  docker exec -i "$mysql_id" sh -c "MYSQL_PWD=\"\$MYSQL_ROOT_PASSWORD\" mysql --batch --skip-column-names -uroot '$database'" <<<"$1"
}
log_bin="$(db_query 'SELECT @@log_bin;')"
trust="$(db_query 'SELECT @@log_bin_trust_function_creators;')"
history="$(db_query "SELECT COALESCE(MAX(CAST(version AS UNSIGNED)),0),SUM(success) FROM flyway_schema_history;" 2>/dev/null || echo '0 0')"
triggers="$(db_query 'SELECT COUNT(*) FROM information_schema.triggers WHERE trigger_schema=DATABASE();')"
global_privileges="$(db_query "SELECT COUNT(*) FROM information_schema.user_privileges WHERE grantee=\"'approval_migrator'@'%'\" AND privilege_type <> 'USAGE';")"
grantable="$(db_query "SELECT COUNT(*) FROM information_schema.schema_privileges WHERE grantee=\"'approval_migrator'@'%'\" AND is_grantable='YES';")"

echo BINLOG_MYSQL_IMAGE="$expected_image"
echo BINLOG_NETWORK_ID="$network_id"
echo BINLOG_MYSQL_CONTAINER_ID="$mysql_id"
echo BINLOG_MIGRATOR_CONTAINER_ID="$migrator_id"
echo BINLOG_ENABLED="$log_bin"
echo BINLOG_TRUST_FUNCTION_CREATORS="$trust"
echo BINLOG_MIGRATOR_EXIT="$migrator_exit"
echo BINLOG_FLYWAY_HISTORY="$history"
echo BINLOG_TRIGGER_COUNT="$triggers"
echo BINLOG_GLOBAL_PRIVILEGES="$global_privileges"
echo BINLOG_GRANTABLE_PRIVILEGES="$grantable"
[[ "$log_bin" == 1 && "$trust" == 0 && "$global_privileges" == 0 && "$grantable" == 0 ]]

if [[ "$migrator_exit" == 0 ]]; then
  [[ "$history" == $'7\t7' && "$triggers" == 17 ]]
  echo BINLOG_TRIGGER_RESULT=PASS_WITH_SCHEMA_PRIVILEGES
else
  grep -E '1419|SUPER privilege|log_bin_trust_function_creators' "$evidence" >/dev/null
  # MySQL retains the failed V5 history row; four earlier migrations succeeded.
  [[ "$history" == $'5\t4' && "$triggers" == 0 ]]
  echo BINLOG_TRIGGER_RESULT=EXPECTED_DEPLOYMENT_PREREQUISITE_FAILURE
fi
