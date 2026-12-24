#!/usr/bin/env bash
set -euo pipefail

APP_DIR=/home/opc/app
JAR_PATH=$(find "$APP_DIR/build/libs" -maxdepth 1 -type f -name '*.jar' -print -quit)

if [[ -z "$JAR_PATH" ]]; then
  echo "No application JAR found"
  exit 1
fi

if ! command -v java >/dev/null; then
  sudo dnf install -y java-17-openjdk-headless
fi

if ! command -v podman >/dev/null; then
  sudo dnf install -y podman
fi

set -a
. "$APP_DIR/.env"
set +a

sudo loginctl enable-linger "$USER"

if ! podman container exists balog-mysql; then
  podman run -d --name balog-mysql --restart=always \
    -e MYSQL_DATABASE=balog \
    -e MYSQL_ROOT_PASSWORD \
    -p 127.0.0.1:3307:3306 \
    -v balog-mysql:/var/lib/mysql \
    docker.io/library/mysql:8.4
else
  podman start balog-mysql >/dev/null 2>&1 || true
fi

if ! podman container exists balog-redis; then
  podman run -d --name balog-redis --restart=always \
    -p 127.0.0.1:6380:6379 \
    -v balog-redis:/data \
    docker.io/library/redis:7
else
  podman start balog-redis >/dev/null 2>&1 || true
fi

for _ in {1..30}; do
  if podman exec -e MYSQL_PWD="$MYSQL_ROOT_PASSWORD" balog-mysql mysqladmin ping -h localhost --silent && podman exec balog-redis redis-cli ping; then
    break
  fi
  sleep 2
done

podman exec -e MYSQL_PWD="$MYSQL_ROOT_PASSWORD" balog-mysql mysqladmin ping -h localhost --silent
podman exec balog-redis redis-cli ping >/dev/null

# 서버를 바꾸기 전에 DB를 백업한다. 실패하면 여기서 멈춰 돌고 있는 서버를 그대로 둔다.
BACKUP_DIR="$APP_DIR/backups"
BACKUP_FILE="$BACKUP_DIR/balog-$(date +%Y%m%d-%H%M%S).sql.gz"
mkdir -p "$BACKUP_DIR"
chmod 700 "$BACKUP_DIR"
rm -f "$BACKUP_DIR"/balog-*.part
(
  umask 077
  podman exec -e MYSQL_PWD="$MYSQL_ROOT_PASSWORD" balog-mysql \
    mysqldump -uroot --single-transaction --no-tablespaces balog | gzip > "$BACKUP_FILE.part"
)
if [[ "$(gzip -dc "$BACKUP_FILE.part" | tail -n 1)" != "-- Dump completed"* ]]; then
  echo "Database backup is incomplete"
  exit 1
fi
mv "$BACKUP_FILE.part" "$BACKUP_FILE"
echo "Database backup: $BACKUP_FILE ($(stat -c %s "$BACKUP_FILE") bytes)"
find "$BACKUP_DIR" -maxdepth 1 -name 'balog-*.sql.gz' | sort -r | tail -n +11 | xargs -r rm -f

if systemctl is-active --quiet firewalld; then
  sudo firewall-cmd --permanent --add-port=8080/tcp
  sudo firewall-cmd --reload
fi

if [[ -f "$APP_DIR/application.pid" ]] && kill -0 "$(cat "$APP_DIR/application.pid")" 2>/dev/null; then
  kill "$(cat "$APP_DIR/application.pid")"
fi

cd "$APP_DIR"
MCP_ENABLED=false MCP_INITIAL_TOKEN= nohup java -jar "$JAR_PATH" > application.log 2>&1 &
echo $! > application.pid

for _ in {1..45}; do
  if curl -fsS http://127.0.0.1:8080/v3/api-docs >/dev/null; then
    exit 0
  fi
  if ! kill -0 "$(cat application.pid)" 2>/dev/null; then
    tail -100 application.log
    exit 1
  fi
  sleep 2
done

tail -100 application.log
exit 1
