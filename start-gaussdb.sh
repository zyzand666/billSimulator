#!/bin/sh
# ============================================================
# 票据业务仿真模拟器 - GaussDB 启动脚本（Linux）
# ------------------------------------------------------------
# 所有连接参数都在同目录的 config/application-gaussdb.yml 中，
# 不需要设置 DB_URL / DB_USERNAME / DB_PASSWORD 等环境变量。
# 后台运行示例：
#   nohup sh start-gaussdb.sh > app.log 2>&1 &
# ============================================================
set -eu

APP_HOME=$(CDPATH= cd "$(dirname "$0")" && pwd)
cd "$APP_HOME"

JAR="$APP_HOME/bill-simulator-0.1.0-SNAPSHOT-gaussdb.jar"
CONFIG="$APP_HOME/config/application-gaussdb.yml"

if [ ! -f "$JAR" ]; then
    echo "找不到 JAR：$JAR" >&2
    exit 1
fi
if [ ! -f "$CONFIG" ]; then
    echo "找不到配置文件：$CONFIG" >&2
    echo "请把 config/application-gaussdb.yml 放到 JAR 同目录的 config/ 下。" >&2
    exit 1
fi

echo "JAR ：$JAR"
echo "配置：$CONFIG"

# 优先使用 JAVA_HOME，其次使用 PATH 中的 java
JAVA_BIN=java
if [ -n "${JAVA_HOME:-}" ] && [ -x "$JAVA_HOME/bin/java" ]; then
    JAVA_BIN="$JAVA_HOME/bin/java"
fi

exec "$JAVA_BIN" -Dfile.encoding=UTF-8 \
    -jar "$JAR" \
    --spring.profiles.active=gaussdb
