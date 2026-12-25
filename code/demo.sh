#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "${BASH_SOURCE[0]}")"

if ! docker info >/dev/null 2>&1 || ! docker compose version >/dev/null 2>&1; then
  echo '请先启动 Docker，并确认当前终端可使用 docker compose。' >&2
  exit 1
fi

# Compose 解析只读命令时也会检查必填变量。启动前再生成本次数据库口令。
export MYSQL_ROOT_PASSWORD=unused MYSQL_PASSWORD=unused MYSQL_MIGRATION_PASSWORD=unused
export ACCEPTANCE_USER_PASSWORD=unused APP_PORT="${APP_PORT:-18080}"
demo() {
  docker compose -p bs-approval-quickstart -f docker-compose.yml -f docker-compose.acceptance.yml "$@"
}

case "${1:-start}" in
  status) demo ps -a; exit ;;
  logs) demo logs --tail=80 migrator backend frontend; exit ;;
  stop)
    echo '停止后，本次演示数据库中的申请和审批记录将丢失。'
    read -r -p '输入 yes 确认停止：' answer
    if [[ $answer == yes ]]; then
      demo down
    fi
    exit ;;
  start) ;;
  *) echo '用法：bash demo.sh [start|status|logs|stop]' >&2; exit 2 ;;
esac

existing=$(demo ps -aq)
if [[ -n $existing ]]; then
  echo '已有演示环境，保留原数据和密码。'
  demo ps -a
  if address=$(demo port frontend 8080 2>/dev/null) && [[ -n $address ]]; then
    echo "访问地址 http://$address"
  else
    echo '用 bash demo.sh logs 查看日志。需要重建时，先保存数据，再执行 bash demo.sh stop。'
    exit 1
  fi
  exit 0
fi

read -r -s -p '设置本次演示账号共用的登录密码：' ACCEPTANCE_USER_PASSWORD
echo
if [[ -z $ACCEPTANCE_USER_PASSWORD ]] || (( $(printf %s "$ACCEPTANCE_USER_PASSWORD" | wc -c) > 72 )); then
  echo '请输入非空且不超过 72 字节的演示密码。' >&2
  exit 1
fi
MYSQL_ROOT_PASSWORD=$(openssl rand -hex 24)
MYSQL_PASSWORD=$(openssl rand -hex 24)
MYSQL_MIGRATION_PASSWORD=$(openssl rand -hex 24)

if ! demo up --build -d --wait --wait-timeout 180; then
  echo '启动未完成。用 bash demo.sh logs 查看日志，或用 bash demo.sh status 查看容器状态。' >&2
  exit 1
fi
echo "访问地址 http://127.0.0.1:$APP_PORT"
echo '员工 employee.rd    部门负责人 manager.rd    财务 finance.approver'
echo '演示数据库为临时存储。停止前请先保存所需记录。'
