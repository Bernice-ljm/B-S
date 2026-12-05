#!/usr/bin/env bash
set -Eeuo pipefail

repo=/mnt/d/Desktop/study/bs
compose_dir="$repo/code"
evidence_dir="$repo/docs/work/5c-2d-5-evidence"
expected_mysql_image=sha256:8c233bad33d520a7aae1c1e619c3a9775f4a1ba2d463d692fada04ec7f40be00
run_id="$(python3 -c 'import secrets; print(secrets.token_hex(5))')"
acceptance_scheme="${ACCEPTANCE_SCHEME:-http}"
[[ "$acceptance_scheme" == http || "$acceptance_scheme" == https ]]
project="bs5c2d5-$acceptance_scheme-$run_id"
database="bs5c2d5_${run_id}"
app_port="$(python3 - <<'PY'
import socket
with socket.socket() as sock:
    sock.bind(('127.0.0.1', 0))
    print(sock.getsockname()[1])
PY
)"

random_secret() {
  python3 -c 'import secrets; print(secrets.token_hex(20))'
}

root_password="$(random_secret)"
app_password="$(random_secret)"
migration_password="$(random_secret)"
acceptance_password="$(random_secret)"
export MYSQL_ROOT_PASSWORD="$root_password"
export MYSQL_DATABASE="$database"
export MYSQL_USER=approval_app
export MYSQL_PASSWORD="$app_password"
export MYSQL_MIGRATION_USER=approval_migrator
export MYSQL_MIGRATION_PASSWORD="$migration_password"
export ACCEPTANCE_USER_PASSWORD="$acceptance_password"
export APP_PORT="$app_port"
export SPRING_PROFILES_ACTIVE=acceptance
export SESSION_COOKIE_SECURE=false

compose=(docker compose -p "$project" -f "$compose_dir/docker-compose.yml" -f "$compose_dir/docker-compose.acceptance.yml")
tls_dir=''
if [[ "$acceptance_scheme" == https ]]; then
  command -v openssl >/dev/null
  # Snap Docker cannot reliably bind-mount WSL's private /tmp namespace.
  tls_dir="$(mktemp -d "$repo/docs/work/.bs5c2d5-tls-XXXXXXXXXX")"
  export HTTPS_CERT_PATH="$tls_dir/server.crt"
  export HTTPS_KEY_PATH="$tls_dir/server.key"
  openssl req -x509 -newkey rsa:2048 -sha256 -nodes -days 1 \
    -subj '/CN=localhost' -addext 'subjectAltName=DNS:localhost,IP:127.0.0.1' \
    -keyout "$HTTPS_KEY_PATH" -out "$HTTPS_CERT_PATH" >/dev/null 2>&1
  export SPRING_PROFILES_ACTIVE=prod
  export SESSION_COOKIE_SECURE=true
  compose+=(-f "$compose_dir/docker-compose.https-acceptance.yml")
fi
mkdir -p "$evidence_dir"
before_containers="$(docker ps -aq | sort)"
before_networks="$(docker network ls -q | sort)"
before_volumes="$(docker volume ls -q | sort)"
before_images="$(docker image ls -q --no-trunc | sort -u)"
mysql_id=''
cleanup_started=0

cleanup() {
  local exit_code=$?
  trap - EXIT INT TERM
  cleanup_started=1
  "${compose[@]}" down --volumes --remove-orphans --rmi local >/dev/null 2>&1 || true
  if [[ -n "$tls_dir" && "$tls_dir" == "$repo"/docs/work/.bs5c2d5-tls-* ]]; then
    rm -rf -- "$tls_dir"
  fi
  unset MYSQL_ROOT_PASSWORD MYSQL_PASSWORD MYSQL_MIGRATION_PASSWORD ACCEPTANCE_USER_PASSWORD
  unset HTTPS_CERT_PATH HTTPS_KEY_PATH SPRING_PROFILES_ACTIVE SESSION_COOKIE_SECURE

  local after_containers after_networks after_volumes existing_containers existing_networks existing_volumes
  after_containers="$(docker ps -aq | sort)"
  after_networks="$(docker network ls -q | sort)"
  after_volumes="$(docker volume ls -q | sort)"
  existing_containers="$(comm -12 <(printf '%s\n' "$before_containers") <(printf '%s\n' "$after_containers"))"
  existing_networks="$(comm -12 <(printf '%s\n' "$before_networks") <(printf '%s\n' "$after_networks"))"
  existing_volumes="$(comm -12 <(printf '%s\n' "$before_volumes") <(printf '%s\n' "$after_volumes"))"

  [[ "$existing_containers" == "$before_containers" ]] && echo CLEANUP_EXISTING_CONTAINERS_UNCHANGED=YES || echo CLEANUP_EXISTING_CONTAINERS_UNCHANGED=NO
  [[ "$existing_networks" == "$before_networks" ]] && echo CLEANUP_EXISTING_NETWORKS_UNCHANGED=YES || echo CLEANUP_EXISTING_NETWORKS_UNCHANGED=NO
  [[ "$existing_volumes" == "$before_volumes" ]] && echo CLEANUP_EXISTING_VOLUMES_UNCHANGED=YES || echo CLEANUP_EXISTING_VOLUMES_UNCHANGED=NO
  if docker ps -a --filter "label=com.docker.compose.project=$project" -q | grep -q .; then
    echo CLEANUP_PROJECT_CONTAINERS=NO
  else
    echo CLEANUP_PROJECT_CONTAINERS=YES
  fi
  if docker network ls --filter "label=com.docker.compose.project=$project" -q | grep -q .; then
    echo CLEANUP_PROJECT_NETWORKS=NO
  else
    echo CLEANUP_PROJECT_NETWORKS=YES
  fi
  if docker volume ls --filter "label=com.docker.compose.project=$project" -q | grep -q .; then
    echo CLEANUP_PROJECT_VOLUMES=NO
  else
    echo CLEANUP_PROJECT_VOLUMES=YES
  fi
  echo COMPOSE_ACCEPTANCE_EXIT_CODE="$exit_code"
  exit "$exit_code"
}
trap cleanup EXIT INT TERM

engine_version="$(docker version --format '{{.Server.Version}}')"
image_id="$(docker image inspect mysql:8.4.13 --format '{{.Id}}')"
echo ENGINE_OBSERVED="$engine_version"
echo MYSQL_IMAGE_OBSERVED="$image_id"
[[ "$engine_version" =~ ^29\. ]]
[[ "$image_id" == "$expected_mysql_image" ]]
echo ENGINE="$engine_version"
echo MYSQL_IMAGE="$image_id"
echo PROJECT="$project"
echo FRONTEND_BIND="$acceptance_scheme://127.0.0.1:$app_port"

config_json="$("${compose[@]}" config --format json)"
CONFIG_JSON="$config_json" ACCEPTANCE_SCHEME="$acceptance_scheme" python3 - <<'PY'
import json, os
cfg = json.loads(os.environ['CONFIG_JSON'])
services = cfg['services']
mysql = services['mysql']
backend = services['backend']
frontend = services['frontend']
for name in ('mysql', 'migrator', 'backend', 'frontend'):
    logging = services[name].get('logging', {})
    assert logging.get('driver') == 'json-file'
    assert logging.get('options') == {'max-file': '5', 'max-size': '10m'}
mysql_targets = {v['target']: v['type'] for v in mysql.get('volumes', [])}
assert mysql_targets.get('/docker-entrypoint-initdb.d/01-create-migration-user.sh') == 'bind'
assert '/var/lib/mysql' not in mysql_targets
assert any('/var/lib/mysql' in value for value in mysql.get('tmpfs', []))
assert not mysql.get('ports')
assert not backend.get('ports')
ports = frontend.get('ports', [])
assert len(ports) == 1 and ports[0]['host_ip'] == '127.0.0.1'
environment = backend.get('environment', {})
if os.environ['ACCEPTANCE_SCHEME'] == 'https':
    assert environment['SPRING_PROFILES_ACTIVE'] == 'prod'
    assert environment['SESSION_COOKIE_SECURE'] == 'true'
else:
    assert environment['SPRING_PROFILES_ACTIVE'] == 'acceptance'
    assert environment['SESSION_COOKIE_SECURE'] == 'false'
assert cfg['networks']['database']['internal'] is True
backend_targets = {v['target']: v['type'] for v in backend.get('volumes', [])}
assert backend_targets == {'/var/lib/approval/attachments': 'volume'}
print('CONFIG_ISOLATION=PASS')
print('CONFIG_MYSQL_DATA=TMPFS_ONLY')
print('CONFIG_PUBLISHED_SERVICES=FRONTEND_ONLY')
PY
unset config_json CONFIG_JSON

DOCKER_BUILDKIT=0 "${compose[@]}" build
"${compose[@]}" up -d

for _ in $(seq 1 90); do
  mysql_id="$("${compose[@]}" ps -q mysql)"
  backend_id="$("${compose[@]}" ps -q backend)"
  frontend_id="$("${compose[@]}" ps -q frontend)"
  migrator_id="$("${compose[@]}" ps -aq migrator)"
  mysql_health="$(docker inspect "$mysql_id" --format '{{if .State.Health}}{{.State.Health.Status}}{{else}}{{.State.Status}}{{end}}' 2>/dev/null || true)"
  backend_health="$(docker inspect "$backend_id" --format '{{if .State.Health}}{{.State.Health.Status}}{{else}}{{.State.Status}}{{end}}' 2>/dev/null || true)"
  frontend_health="$(docker inspect "$frontend_id" --format '{{if .State.Health}}{{.State.Health.Status}}{{else}}{{.State.Status}}{{end}}' 2>/dev/null || true)"
  migrator_exit="$(docker inspect "$migrator_id" --format '{{.State.ExitCode}}' 2>/dev/null || true)"
  migrator_status="$(docker inspect "$migrator_id" --format '{{.State.Status}}' 2>/dev/null || true)"
  if [[ "$mysql_health" == healthy && "$backend_health" == healthy && "$frontend_health" == healthy && "$migrator_status" == exited && "$migrator_exit" == 0 ]]; then
    break
  fi
  sleep 2
done
[[ "$mysql_health" == healthy ]]
[[ "$backend_health" == healthy ]]
[[ "$frontend_health" == healthy ]]
[[ "$migrator_status" == exited && "$migrator_exit" == 0 ]]
echo MYSQL_HEALTH="$mysql_health"
echo MIGRATOR_EXIT="$migrator_exit"
echo BACKEND_HEALTH="$backend_health"
echo FRONTEND_HEALTH="$frontend_health"

actual_mysql_image="$(docker inspect "$mysql_id" --format '{{.Image}}')"
mysql_mounts="$(docker inspect "$mysql_id" --format '{{range .Mounts}}{{.Destination}}:{{.Type}}:{{.RW}};{{end}}')"
mysql_tmpfs="$(docker inspect "$mysql_id" --format '{{json .HostConfig.Tmpfs}}')"
mysql_ports="$(docker inspect "$mysql_id" --format '{{json .NetworkSettings.Ports}}')"
echo RUNTIME_MYSQL_IMAGE="$actual_mysql_image"
echo RUNTIME_MYSQL_MOUNTS="$mysql_mounts"
echo RUNTIME_MYSQL_TMPFS="$mysql_tmpfs"
echo RUNTIME_MYSQL_PORTS="$mysql_ports"
[[ "$actual_mysql_image" == "$expected_mysql_image" ]]
[[ "$(docker inspect "$mysql_id" --format '{{len .Mounts}}')" == 1 ]]
[[ "$mysql_mounts" == '/docker-entrypoint-initdb.d/01-create-migration-user.sh:bind:false;' ]]
[[ "$mysql_tmpfs" == *'/var/lib/mysql'* ]]
MYSQL_PORTS="$mysql_ports" python3 -c 'import json, os; assert all(value is None for value in json.loads(os.environ["MYSQL_PORTS"]).values())'
unset MYSQL_PORTS
echo RUNTIME_MYSQL_ISOLATION=PASS

for service in mysql migrator backend frontend; do
  service_id="$("${compose[@]}" ps -aq "$service")"
  [[ "$(docker inspect "$service_id" --format '{{.HostConfig.LogConfig.Type}}')" == json-file ]]
  [[ "$(docker inspect "$service_id" --format '{{index .HostConfig.LogConfig.Config "max-size"}}')" == 10m ]]
  [[ "$(docker inspect "$service_id" --format '{{index .HostConfig.LogConfig.Config "max-file"}}')" == 5 ]]
done
echo RUNTIME_LOG_ROTATION=PASS

base_url="$acceptance_scheme://127.0.0.1:$app_port"
curl_args=(--fail --silent --show-error)
[[ "$acceptance_scheme" == https ]] && curl_args+=(--insecure)
curl "${curl_args[@]}" "$base_url/" >/dev/null
curl "${curl_args[@]}" "$base_url/applications" | grep -q '<div id="app"'
curl "${curl_args[@]}" "$base_url/actuator/health" | grep -q '"status":"UP"'
curl "${curl_args[@]}" -o /dev/null "$base_url/api/auth/csrf"
echo PROTOCOL_SMOKE=PASS

export E2E_BASE_URL="$base_url"
export E2E_USER_PASSWORD="$acceptance_password"
export E2E_IGNORE_HTTPS_ERRORS="$([[ "$acceptance_scheme" == https ]] && echo true || echo false)"
export E2E_EXPECT_SECURE_COOKIES="$([[ "$acceptance_scheme" == https ]] && echo true || echo false)"
export WSLENV=E2E_BASE_URL:E2E_USER_PASSWORD:E2E_IGNORE_HTTPS_ERRORS:E2E_EXPECT_SECURE_COOKIES
observed_base_url="$(/mnt/c/Windows/System32/WindowsPowerShell/v1.0/powershell.exe -NoProfile -Command '$env:E2E_BASE_URL')"
observed_base_url="${observed_base_url//$'\r'/}"
[[ "$observed_base_url" == "$E2E_BASE_URL" ]]
/mnt/c/Windows/System32/WindowsPowerShell/v1.0/powershell.exe -NoProfile -Command 'Set-Location -LiteralPath "D:\Desktop\study\bs\code\frontend"; npm run test:e2e' 2>&1 | tee "$evidence_dir/playwright-$acceptance_scheme-output.txt"
unset E2E_BASE_URL E2E_USER_PASSWORD E2E_IGNORE_HTTPS_ERRORS E2E_EXPECT_SECURE_COOKIES WSLENV observed_base_url
echo PLAYWRIGHT=PASS

db_query() {
  docker exec -i "$mysql_id" sh -c 'MYSQL_PWD="$MYSQL_ROOT_PASSWORD" mysql --batch --skip-column-names -uroot "$MYSQL_DATABASE"' <<<"$1"
}

echo DATABASE_VERIFICATION_STARTED=YES
latest_version="$(db_query 'SELECT version FROM flyway_schema_history WHERE success=1 ORDER BY installed_rank DESC LIMIT 1;')"
migration_count="$(db_query 'SELECT COUNT(*) FROM flyway_schema_history WHERE success=1;')"
echo FLYWAY_OBSERVED="V$latest_version/$migration_count"
[[ "$latest_version" == 7 && "$migration_count" == 7 ]]
relationship_mismatch="$(db_query "SELECT COUNT(*) FROM approval_logs l LEFT JOIN workflow_instances i ON i.id=l.instance_id AND i.application_id=l.application_id LEFT JOIN workflow_instance_nodes n ON n.id=l.node_id AND n.instance_id=l.instance_id LEFT JOIN workflow_node_tasks t ON t.id=l.task_id AND t.node_id=l.node_id WHERE l.relationship_state='READY' AND (i.id IS NULL OR (l.node_id IS NOT NULL AND n.id IS NULL) OR (l.task_id IS NOT NULL AND t.id IS NULL));")"
legacy_count="$(db_query "SELECT COUNT(*) FROM approval_logs WHERE relationship_state='LEGACY_UNVERIFIED';")"
echo APPROVAL_LOG_OBSERVED="mismatches=$relationship_mismatch,legacy=$legacy_count"
[[ "$relationship_mismatch" == 0 && "$legacy_count" == 0 ]]
counts="$(db_query "SELECT CONCAT((SELECT COUNT(*) FROM applications),',',(SELECT COUNT(*) FROM workflow_instances),',',(SELECT COUNT(*) FROM workflow_instance_nodes),',',(SELECT COUNT(*) FROM workflow_node_tasks),',',(SELECT COUNT(*) FROM approval_logs));")"
trigger_count="$(db_query "SELECT COUNT(*) FROM information_schema.triggers WHERE trigger_schema=DATABASE();")"
log_bin="$(db_query 'SELECT @@log_bin;')"
app_dml_count="$(db_query "SELECT COUNT(*) FROM information_schema.schema_privileges WHERE grantee=\"'approval_app'@'%'\" AND table_schema=DATABASE() AND privilege_type IN ('SELECT','INSERT','UPDATE','DELETE');")"
app_forbidden_count="$(db_query "SELECT COUNT(*) FROM information_schema.schema_privileges WHERE grantee=\"'approval_app'@'%'\" AND privilege_type IN ('CREATE','ALTER','DROP','TRIGGER','GRANT OPTION');")"
migrator_required_count="$(db_query "SELECT COUNT(*) FROM information_schema.schema_privileges WHERE grantee=\"'approval_migrator'@'%'\" AND table_schema=DATABASE() AND privilege_type IN ('SELECT','INSERT','UPDATE','DELETE','CREATE','DROP','ALTER','INDEX','REFERENCES','CREATE TEMPORARY TABLES','TRIGGER');")"
global_privilege_count="$(db_query "SELECT COUNT(*) FROM information_schema.user_privileges WHERE grantee IN (\"'approval_app'@'%'\",\"'approval_migrator'@'%'\") AND privilege_type <> 'USAGE';")"
grantable_count="$(db_query "SELECT (SELECT COUNT(*) FROM information_schema.user_privileges WHERE grantee IN (\"'approval_app'@'%'\",\"'approval_migrator'@'%'\") AND is_grantable='YES') + (SELECT COUNT(*) FROM information_schema.schema_privileges WHERE grantee IN (\"'approval_app'@'%'\",\"'approval_migrator'@'%'\") AND is_grantable='YES');")"
echo DATABASE_PRIVILEGES_OBSERVED="app_dml=$app_dml_count,app_forbidden=$app_forbidden_count,migrator_required=$migrator_required_count,global=$global_privilege_count,grantable=$grantable_count"
[[ "$app_dml_count" == 4 && "$app_forbidden_count" == 0 ]]
[[ "$migrator_required_count" == 11 && "$global_privilege_count" == 0 && "$grantable_count" == 0 ]]
echo FLYWAY="V$latest_version/$migration_count"
echo BUSINESS_ROW_COUNTS="applications,instances,nodes,tasks,logs=$counts"
echo APPROVAL_LOG_RELATIONSHIP_MISMATCHES="$relationship_mismatch"
echo APPROVAL_LOG_LEGACY_ROWS="$legacy_count"
echo TRIGGER_COUNT="$trigger_count"
echo LOG_BIN="$log_bin"
echo DATABASE_GRANTS=PASS

"${compose[@]}" logs --no-color >"$evidence_dir/compose.log"
if grep -R -n -F "$root_password" "$evidence_dir" >/dev/null ||
   grep -R -n -F "$app_password" "$evidence_dir" >/dev/null ||
   grep -R -n -F "$migration_password" "$evidence_dir" >/dev/null ||
   grep -R -n -F "$acceptance_password" "$evidence_dir" >/dev/null; then
  echo SENSITIVE_LOG_SCAN=FAIL
  exit 1
fi
if grep -n -i -E 'JSESSIONID=|X-CSRF-TOKEN:' "$evidence_dir/compose.log" >/dev/null; then
  echo SENSITIVE_LOG_SCAN=FAIL
  exit 1
fi
echo SENSITIVE_LOG_SCAN=PASS
echo COMPOSE_ACCEPTANCE=PASS
