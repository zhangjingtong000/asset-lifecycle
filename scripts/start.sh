#!/usr/bin/env bash
# 启动脚本（Git Bash / Linux / macOS 通用）：端口、日志、pid 管理
# 运行时优先用内置 JRE（runtime/bin/java），找不到才回退系统 java——
# 交付包自带 runtime 后，用户不需要自己安装 Java。
# 用法：scripts/start.sh [--port 8080] [--jar path] [--foreground]
set -euo pipefail

BASE="$(cd "$(dirname "$0")/.." && pwd)"
APP_NAME="asset-management"
PID_FILE="$BASE/tmp/${APP_NAME}.pid"
LOG_FILE="${ASSET_LOG:-$BASE/tmp/asset.log}"
PORT="${ASSET_PORT:-8080}"

# jar 定位：显式指定 > 源码树构建产物 > 当前目录 > 上一级目录（交付包布局）
JAR="${ASSET_JAR:-}"
if [ -z "$JAR" ]; then
  for cand in \
    "$BASE/server/target/${APP_NAME}-1.0.0.jar" \
    "$BASE/${APP_NAME}-1.0.0.jar" \
    "$BASE/../${APP_NAME}-1.0.0.jar"; do
    if [ -f "$cand" ]; then JAR="$cand"; break; fi
  done
fi
[ -z "$JAR" ] && JAR="$BASE/server/target/${APP_NAME}-1.0.0.jar"

# 运行时定位：内置 JRE 优先（源码树 runtime/ 或交付包根 runtime/），否则系统 java
JAVA_EXE=""
for cand in "$BASE/runtime/bin/java" "$BASE/../runtime/bin/java"; do
  if [ -x "$cand" ]; then JAVA_EXE="$cand"; echo "[start] 使用内置运行时：$cand"; break; fi
done
if [ -z "$JAVA_EXE" ]; then
  if command -v java >/dev/null 2>&1; then
    JAVA_EXE="java"
    echo "[start] 未找到内置运行时，改用系统 Java"
  else
    echo "[start] 既没有内置运行时，系统里也没有 Java；请确认 runtime/ 完整" >&2
    exit 1
  fi
fi

while [ $# -gt 0 ]; do
  case "$1" in
    --port) PORT="$2"; shift 2 ;;
    --jar) JAR="$2"; shift 2 ;;
    --foreground) FOREGROUND=1; shift ;;
    *) echo "未知参数: $1" >&2; exit 2 ;;
  esac
done

mkdir -p "$BASE/tmp"

if [ ! -f "$JAR" ]; then
  echo "[start] 未找到产物 $JAR，先执行 scripts/build.sh 构建（前端产物不随仓库分发）…" >&2
  bash "$BASE/scripts/build.sh"
fi

if [ -f "$PID_FILE" ] && kill -0 "$(cat "$PID_FILE")" 2>/dev/null; then
  echo "[start] 已在运行，pid=$(cat "$PID_FILE")，端口 $PORT"
  exit 0
fi

# 端口占用检查（已运行实例不允许静默再启；否则 repackage 会因文件占用静默跳过）
if command -v netstat >/dev/null 2>&1; then
  if netstat -ano 2>/dev/null | grep -qE "[:.]${PORT}[[:space:]].*LISTENING"; then
    echo "[start] 端口 $PORT 已被占用，请先执行 scripts/stop.sh 或更换端口" >&2
    exit 1
  fi
fi

# 生产部署务必通过环境变量覆盖令牌密钥：export APP_TOKEN_SECRET=<64位随机>
if [ "${FOREGROUND:-0}" = "1" ]; then
  echo "[start] 前台启动，端口 $PORT"
  exec "$JAVA_EXE" -jar "$JAR" --server.port="$PORT"
fi

echo "[start] 后台启动：jar=$JAR port=$PORT log=$LOG_FILE"
nohup "$JAVA_EXE" -jar "$JAR" --server.port="$PORT" >>"$LOG_FILE" 2>&1 &
echo $! > "$PID_FILE"
echo "[start] pid=$(cat "$PID_FILE")，等待就绪…"

for i in $(seq 1 30); do
  sleep 1
  if curl -fsS "http://localhost:${PORT}/health" >/dev/null 2>&1; then
    echo "[start] 启动成功：http://localhost:${PORT}  （/health 已就绪）"
    exit 0
  fi
done

echo "[start] 30s 内 /health 未就绪，请查看日志：$LOG_FILE" >&2
exit 1
