#!/usr/bin/env bash
set -euo pipefail

suffix="$(date +%s)-$RANDOM"
container="bs-2d4-mysql-$suffix"
network="bs-2d4-net-$suffix"
database="bs2d4_${RANDOM}_${RANDOM}"
user="stage2d4"
root_password="$(openssl rand -hex 24)"
password="$(openssl rand -hex 24)"
proxy_pid=""
container_id=""
network_id=""
initial_containers="$(docker ps -aq --no-trunc | sort)"
initial_networks="$(docker network ls -q --no-trunc | sort)"
initial_volumes="$(docker volume ls -q | sort)"
initial_images="$(docker image ls -q --no-trunc | sort -u)"

cleanup() {
  if [[ -n "$proxy_pid" ]]; then kill "$proxy_pid" 2>/dev/null || true; wait "$proxy_pid" 2>/dev/null || true; fi
  if [[ -n "$container_id" ]]; then docker rm -f "$container_id" >/dev/null 2>&1 || true; fi
  if [[ -n "$network_id" ]]; then docker network rm "$network_id" >/dev/null 2>&1 || true; fi
  [[ -z "$container_id" || -z "$(docker ps -aq --no-trunc --filter "id=$container_id")" ]] && echo "CLEANUP_CONTAINER=YES" || echo "CLEANUP_CONTAINER=NO"
  [[ -z "$network_id" || -z "$(docker network ls -q --no-trunc --filter "id=$network_id")" ]] && echo "CLEANUP_NETWORK=YES" || echo "CLEANUP_NETWORK=NO"
  [[ -z "$proxy_pid" ]] || { kill -0 "$proxy_pid" 2>/dev/null && echo "CLEANUP_PROXY=NO" || echo "CLEANUP_PROXY=YES"; }
  [[ "$initial_containers" == "$(docker ps -aq --no-trunc | sort)" ]] && echo "EXISTING_CONTAINERS_UNCHANGED=YES" || echo "EXISTING_CONTAINERS_UNCHANGED=NO"
  [[ "$initial_networks" == "$(docker network ls -q --no-trunc | sort)" ]] && echo "EXISTING_NETWORKS_UNCHANGED=YES" || echo "EXISTING_NETWORKS_UNCHANGED=NO"
  [[ "$initial_volumes" == "$(docker volume ls -q | sort)" ]] && echo "EXISTING_VOLUMES_UNCHANGED=YES" || echo "EXISTING_VOLUMES_UNCHANGED=NO"
  [[ "$initial_images" == "$(docker image ls -q --no-trunc | sort -u)" ]] && echo "EXISTING_IMAGES_UNCHANGED=YES" || echo "EXISTING_IMAGES_UNCHANGED=NO"
  unset root_password password
}
trap cleanup EXIT INT TERM

engine="$(docker version --format '{{.Server.Version}}')"
image="$(docker image inspect mysql:8.4.13 --format '{{.Id}}')"
[[ "$engine" =~ ^29\. ]]
[[ "$image" == "sha256:8c233bad33d520a7aae1c1e619c3a9775f4a1ba2d463d692fada04ec7f40be00" ]]

network_id="$(docker network create --internal "$network")"
container_id="$(docker run -d --name "$container" --network "$network" --restart no \
  --tmpfs /var/lib/mysql:rw,noexec,nosuid,size=1g \
  -e MYSQL_ROOT_PASSWORD="$root_password" -e MYSQL_DATABASE="$database" \
  mysql:8.4.13 --skip-log-bin)"

for _ in $(seq 1 90); do
  if docker exec "$container_id" mysqladmin ping -uroot -p"$root_password" --silent >/dev/null 2>&1; then break; fi
  sleep 1
done
docker exec "$container_id" mysqladmin ping -uroot -p"$root_password" --silent >/dev/null

container_ip="$(docker inspect "$container_id" --format "{{with index .NetworkSettings.Networks \"$network\"}}{{.IPAddress}}{{end}}")"
[[ -n "$container_ip" ]]
for _ in $(seq 1 30); do
  if docker exec "$container_id" mysqladmin ping -h"$container_ip" -uroot -p"$root_password" --silent >/dev/null 2>&1; then break; fi
  sleep 1
done
docker exec "$container_id" mysqladmin ping -h"$container_ip" -uroot -p"$root_password" --silent >/dev/null
[[ "$(docker inspect "$container_id" --format '{{len .Mounts}}')" == "0" ]]
[[ "$(docker inspect "$container_id" --format '{{.HostConfig.RestartPolicy.Name}}')" == "no" ]]
[[ "$(docker exec "$container_id" sh -c "awk 'NR>1 && \$2==\"00000000\" {count++} END {print count+0}' /proc/net/route")" == "0" ]]
[[ "$(docker exec "$container_id" mysql -h"$container_ip" -N -uroot -p"$root_password" -e 'SELECT @@log_bin')" == "0" ]]

sql="CREATE USER '$user'@'%' IDENTIFIED BY '$password';
GRANT SELECT,INSERT,UPDATE,DELETE,CREATE,DROP,ALTER,INDEX,REFERENCES,CREATE TEMPORARY TABLES,TRIGGER ON \`$database\`.* TO '$user'@'%';
GRANT SELECT,INSERT,UPDATE,DELETE,CREATE,DROP,ALTER,INDEX,REFERENCES,CREATE TEMPORARY TABLES,TRIGGER ON \`v3\_constraints\_%\`.* TO '$user'@'%';
GRANT SELECT,INSERT,UPDATE,DELETE,CREATE,DROP,ALTER,INDEX,REFERENCES,CREATE TEMPORARY TABLES,TRIGGER ON \`v3\_precheck\_%\`.* TO '$user'@'%';
GRANT SELECT,INSERT,UPDATE,DELETE,CREATE,DROP,ALTER,INDEX,REFERENCES,CREATE TEMPORARY TABLES,TRIGGER ON \`v4\_structure\_%\`.* TO '$user'@'%';
GRANT SELECT,INSERT,UPDATE,DELETE,CREATE,DROP,ALTER,INDEX,REFERENCES,CREATE TEMPORARY TABLES,TRIGGER ON \`v4\_upgrade\_%\`.* TO '$user'@'%';
GRANT SELECT,INSERT,UPDATE,DELETE,CREATE,DROP,ALTER,INDEX,REFERENCES,CREATE TEMPORARY TABLES,TRIGGER ON \`v4\_constraints\_%\`.* TO '$user'@'%';
GRANT SELECT,INSERT,UPDATE,DELETE,CREATE,DROP,ALTER,INDEX,REFERENCES,CREATE TEMPORARY TABLES,TRIGGER ON \`v4\_cascade\_%\`.* TO '$user'@'%';
GRANT SELECT,INSERT,UPDATE,DELETE,CREATE,DROP,ALTER,INDEX,REFERENCES,CREATE TEMPORARY TABLES,TRIGGER ON \`v4\_precheck\_%\`.* TO '$user'@'%';
GRANT SELECT,INSERT,UPDATE,DELETE,CREATE,DROP,ALTER,INDEX,REFERENCES,CREATE TEMPORARY TABLES,TRIGGER ON \`v5\_snapshot\_%\`.* TO '$user'@'%';
GRANT SELECT,INSERT,UPDATE,DELETE,CREATE,DROP,ALTER,INDEX,REFERENCES,CREATE TEMPORARY TABLES,TRIGGER ON \`v6\_approval\_log\_%\`.* TO '$user'@'%';
GRANT SELECT,INSERT,UPDATE,DELETE,CREATE,DROP,ALTER,INDEX,REFERENCES,CREATE TEMPORARY TABLES,TRIGGER ON \`v7\_template\_%\`.* TO '$user'@'%';"
docker exec -i "$container_id" mysql -h"$container_ip" -uroot -p"$root_password" <<< "$sql"

port="$(python3 -c 'import socket;s=socket.socket();s.bind(("127.0.0.1",0));print(s.getsockname()[1]);s.close()')"
python3 - "$container_ip" "$port" <<'PY' &
import select, socket, sys, threading
target=sys.argv[1]; port=int(sys.argv[2])
listener=socket.socket(); listener.setsockopt(socket.SOL_SOCKET,socket.SO_REUSEADDR,1)
listener.bind(('127.0.0.1',port)); listener.listen()
def relay(client):
    upstream=socket.create_connection((target,3306))
    sockets=[client,upstream]
    try:
        while True:
            readable,_,_=select.select(sockets,[],[],30)
            if not readable: continue
            for source in readable:
                data=source.recv(65536)
                if not data: return
                (upstream if source is client else client).sendall(data)
    finally:
        client.close(); upstream.close()
while True:
    client,_=listener.accept(); threading.Thread(target=relay,args=(client,),daemon=True).start()
PY
proxy_pid="$!"
for _ in $(seq 1 30); do (echo >/dev/tcp/127.0.0.1/"$port") >/dev/null 2>&1 && break; sleep 1; done

export STAGE2A_TEST_DB_URL="jdbc:mysql://127.0.0.1:${port}/${database}?useUnicode=true&characterEncoding=UTF-8&connectionCollation=utf8mb4_0900_ai_ci&connectionTimeZone=Asia/Shanghai&forceConnectionTimeZoneToSession=true&useSSL=false&allowPublicKeyRetrieval=true"
export STAGE2A_TEST_DB_USERNAME="$user"
export STAGE2A_TEST_DB_PASSWORD="$password"
export WSLENV="${WSLENV:+$WSLENV:}STAGE2A_TEST_DB_URL:STAGE2A_TEST_DB_USERNAME:STAGE2A_TEST_DB_PASSWORD"

echo "ENGINE=$engine"
echo "IMAGE=$image"
echo "CONTAINER_ID=$container_id"
echo "NETWORK_ID=$network_id"
echo "PROXY=127.0.0.1:$port"
echo "CONTAINER_IP=$container_ip"
echo "DATABASE=$database"

cd /mnt/d/Desktop/study/bs/code/backend
/mnt/c/Windows/System32/WindowsPowerShell/v1.0/powershell.exe -NoProfile \
  -Command '& .\mvnw.cmd verify; exit $LASTEXITCODE'
