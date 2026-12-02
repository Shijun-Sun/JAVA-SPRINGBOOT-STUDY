#!/usr/bin/env bash
# 建立 主 → 从 的 GTID 复制，并把从库设为只读。可重复执行：已经在复制则跳过。
# 用法：在 replication-lab 目录下执行  ./scripts/setup-replication.sh
set -euo pipefail

PRIMARY=repl-primary
REPLICA=repl-replica
PW=root123456

mysql_primary() { docker exec -i "$PRIMARY" mysql -uroot -p"$PW" "$@" 2>&1 | grep -v "Using a password" || true; }
mysql_replica() { docker exec -i "$REPLICA" mysql -uroot -p"$PW" "$@" 2>&1 | grep -v "Using a password" || true; }

echo "[1/4] 等待两个容器就绪"
for c in "$PRIMARY" "$REPLICA"; do
  for i in $(seq 1 60); do
    docker exec "$c" mysqladmin ping -h 127.0.0.1 -uroot -p"$PW" >/dev/null 2>&1 && break
    sleep 2
  done
done

echo "[2/4] 主库：创建复制专用账号 repl（只有 REPLICATION SLAVE 权限，不用 root 做复制）"
mysql_primary -e "CREATE USER IF NOT EXISTS 'repl'@'%' IDENTIFIED BY 'repl123456'; GRANT REPLICATION SLAVE ON *.* TO 'repl'@'%';"

if [ -n "$(mysql_replica -N -e 'SELECT SERVICE_STATE FROM performance_schema.replication_connection_status' | grep -E '^(ON|CONNECTING)$' || true)" ]; then
  echo "[3/4] 从库已经在复制，跳过 CHANGE REPLICATION SOURCE"
else
  echo "[3/4] 从库：指向主库并启动复制（GTID 自动定位）"
  # GET_SOURCE_PUBLIC_KEY=1：MySQL 8 默认 caching_sha2_password，没有 TLS 时需要取主库公钥才能认证
  mysql_replica -e "CHANGE REPLICATION SOURCE TO SOURCE_HOST='primary', SOURCE_PORT=3306, SOURCE_USER='repl', SOURCE_PASSWORD='repl123456', SOURCE_AUTO_POSITION=1, GET_SOURCE_PUBLIC_KEY=1; START REPLICA;"
fi

echo "[4/4] 从库设为只读（SET PERSIST：写入 mysqld-auto.cnf，容器重启后仍然有效）"
mysql_replica -e "SET PERSIST super_read_only=ON; SET PERSIST read_only=ON;"

echo "完成。检查：docker exec -it $REPLICA mysql -uroot -p$PW -e 'SHOW REPLICA STATUS\\G'"
