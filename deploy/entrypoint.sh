#!/bin/bash
set -e

DATADIR=/var/lib/mysql
SOCKET=/run/mysqld/mysqld.sock
mkdir -p /run/mysqld "$DATADIR"
chown -R mysql:mysql /run/mysqld "$DATADIR"

# 首次启动时初始化 MariaDB 数据目录
if [ ! -d "$DATADIR/mysql" ]; then
  mariadb-install-db --user=mysql --datadir="$DATADIR" --auth-root-authentication-method=normal >/tmp/mariadb-init.log 2>&1
fi

# 启动内置 MariaDB（仅监听 127.0.0.1，不对外暴露）
mysqld_safe --user=mysql --datadir="$DATADIR" --socket="$SOCKET" \
  --bind-address=127.0.0.1 --port=3306 \
  --innodb-buffer-pool-size=64M --performance-schema=OFF \
  --max-connections=30 >/tmp/mariadb.log 2>&1 &

for i in $(seq 1 60); do
  if mysqladmin --socket="$SOCKET" ping --silent >/dev/null 2>&1; then
    break
  fi
  sleep 1
done

mysql --socket="$SOCKET" -uroot <<'SQL'
CREATE DATABASE IF NOT EXISTS software_eng CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci;
CREATE USER IF NOT EXISTS 'seta'@'%' IDENTIFIED BY 'seta2016';
GRANT ALL PRIVILEGES ON software_eng.* TO 'seta'@'%';
FLUSH PRIVILEGES;
SQL

# 首次启动导入建表 + 演示数据；之后重启保留容器内数据
TABLE_COUNT=$(mysql --socket="$SOCKET" -N -B -uroot -e \
  "SELECT COUNT(*) FROM information_schema.tables WHERE table_schema='software_eng' AND table_name='course';")
if [ "$TABLE_COUNT" = "0" ]; then
  mysql --socket="$SOCKET" -uroot software_eng < /app/seed.sql
fi

exec java -Xmx256m -Xss512k -jar /app/app.jar \
  --server.port="${PORT:-8080}" \
  --spring.datasource.url="jdbc:mysql://127.0.0.1:3306/software_eng?useSSL=false&allowPublicKeyRetrieval=true&characterEncoding=utf8&serverTimezone=Asia/Shanghai" \
  --spring.datasource.username=seta \
  --spring.datasource.password=seta2016 \
  --spring.sql.init.mode=always \
  --spring.sql.init.schema-locations=classpath:sql/demo-data.sql