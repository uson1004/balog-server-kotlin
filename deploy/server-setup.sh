#!/usr/bin/env bash
# 내돈내룰 서버 준비(Ubuntu 24.04, 여러 번 돌려도 됨). deploy/ 폴더째 서버에 올린 뒤 root로 실행한다.
# 비밀값은 서버에서 무작위로 만들어 /etc/naedon/env에만 둔다.
set -euo pipefail
cd "$(dirname "$0")"
# 같은 기계의 다른 서비스가 패키지 설치 때문에 재시작되지 않게 한다.
export DEBIAN_FRONTEND=noninteractive NEEDRESTART_SUSPEND=1

mkdir -p /etc/systemd/system/mysql.service.d /etc/systemd/system/redis-server.service.d /etc/mysql/conf.d
cat > /etc/mysql/conf.d/naedon.cnf <<'C'
[mysqld]
bind-address = 127.0.0.1
mysqlx = 0
innodb_buffer_pool_size = 64M
performance_schema = OFF
max_connections = 30
binlog_expire_logs_seconds = 259200
C
printf '[Service]\nMemoryMax=600M\nOOMScoreAdjust=600\nCPUWeight=20\n' > /etc/systemd/system/mysql.service.d/naedon.conf
printf '[Service]\nMemoryMax=100M\nCPUWeight=20\n' > /etc/systemd/system/redis-server.service.d/naedon.conf

apt-get install -y -q --no-install-recommends --no-upgrade mysql-server redis-server openjdk-21-jre-headless
systemctl daemon-reload
systemctl restart mysql redis-server

id naedon >/dev/null 2>&1 || useradd --system --home-dir /opt/naedon --shell /usr/sbin/nologin naedon
install -d -m 750 -o root -g naedon /opt/naedon /etc/naedon

if [[ ! -f /etc/naedon/env ]]; then
  db_password=$(openssl rand -hex 24)
  (umask 077; cat > /etc/naedon/env <<C
SERVER_ADDRESS=127.0.0.1
SERVER_PORT=8796
SPRING_JPA_SHOW_SQL=false
APP_PUBLIC_URL=${PUBLIC_URL:?PUBLIC_URL이 필요함}
MYSQL_URL=jdbc:mysql://127.0.0.1:3306/balog?useSSL=false&allowPublicKeyRetrieval=true&characterEncoding=UTF-8
MYSQL_USERNAME=naedon
MYSQL_PASSWORD=$db_password
REDIS_HOST=127.0.0.1
REDIS_PORT=6379
JWT_SECRET=$(openssl rand -hex 32)
HEADER=Authorization
PREFIX=Bearer
ACCESS_EXP=3600
REFRESH_EXP=1209600
GEMINI_API_KEY=
FCM_ENABLED=false
HERMES_WEBHOOK_ENABLED=false
MCP_ENABLED=false
MCP_LINKED_USER_ID=00000000-0000-4000-8000-000000000001
MCP_ALLOW_RULE_WRITES=false
MCP_INITIAL_TOKEN=
C
  )
  chown root:naedon /etc/naedon/env
  chmod 640 /etc/naedon/env
fi
db_password=$(sed -n 's/^MYSQL_PASSWORD=//p' /etc/naedon/env)
mysql <<C
CREATE DATABASE IF NOT EXISTS balog CHARACTER SET utf8mb4;
CREATE USER IF NOT EXISTS 'naedon'@'localhost';
ALTER USER 'naedon'@'localhost' IDENTIFIED BY '$db_password';
GRANT ALL PRIVILEGES ON balog.* TO 'naedon'@'localhost';
C

# GitHub Actions용 계정: 등록한 키로는 naedon-deploy 하나만 실행할 수 있다. 공개 키는 DEPLOY_PUBKEY로 넘긴다.
id naedon-ci >/dev/null 2>&1 || useradd --system --create-home --home-dir /var/lib/naedon-ci --shell /bin/bash naedon-ci
echo 'naedon-ci ALL=(root) NOPASSWD: /usr/local/sbin/naedon-deploy ""' > /etc/sudoers.d/naedon-ci.new
chmod 440 /etc/sudoers.d/naedon-ci.new
visudo -cqf /etc/sudoers.d/naedon-ci.new
mv /etc/sudoers.d/naedon-ci.new /etc/sudoers.d/naedon-ci
if [[ -n "${DEPLOY_PUBKEY:-}" ]]; then
  install -d -m 755 /var/lib/naedon-ci/.ssh
  echo "restrict,command=\"sudo -n /usr/local/sbin/naedon-deploy\" $DEPLOY_PUBKEY" > /var/lib/naedon-ci/.ssh/authorized_keys
  chmod 644 /var/lib/naedon-ci/.ssh/authorized_keys
fi

install -m 755 naedon-deploy naedon-backup /usr/local/sbin/
install -m 644 naedon.service naedon-backup.service naedon-backup.timer /etc/systemd/system/
systemctl daemon-reload
systemctl enable -q naedon
systemctl enable -q --now naedon-backup.timer

# 가져오기 화면은 로그인이 없다. 내 기기만 들어오는 Tailscale 주소로만 연다(예: IMPORT_LISTEN=100.x.y.z:8798).
# IMPORT_HOSTS에는 브라우저 주소창에 칠 주소를 쉼표로 적는다. 바뀐 값은 다음 배포 때 적용된다.
if [[ -n "${IMPORT_LISTEN:-}" ]]; then
  [[ "$IMPORT_LISTEN" == 100.*:* ]] || { echo "IMPORT_LISTEN은 Tailscale 주소여야 함"; exit 1; }
  sed -i '/^STATEMENT_IMPORT_/d' /etc/naedon/env
  printf 'STATEMENT_IMPORT_PORT=8797\nSTATEMENT_IMPORT_HOSTS=%s\n' "$IMPORT_LISTEN${IMPORT_HOSTS:+,$IMPORT_HOSTS}" >> /etc/naedon/env
  sed "s/@LISTEN@/$IMPORT_LISTEN/" naedon-import.socket > /etc/systemd/system/naedon-import.socket
  install -m 644 naedon-import.service /etc/systemd/system/naedon-import.service
  chmod 644 /etc/systemd/system/naedon-import.socket
  systemctl daemon-reload
  systemctl enable -q naedon-import.socket
  systemctl restart naedon-import.socket
fi
echo "준비 끝. 다음: naedon-deploy < app.jar"
