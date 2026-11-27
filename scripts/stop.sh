#!/usr/bin/env bash
# 停止脚本：优先按 pid 文件优雅停止，超时后强杀；清理 pid 文件
set -euo pipefail

BASE="$(cd "$(dirname "$0")/.." && pwd)"
APP_NAME="asset-management"
PID_FILE="$BASE/tmp/${APP_NAME}.pid"
PORT="${ASSET_PORT:-8080}"

PID=""
if [ -f "$PID_FILE" ]; then
  PID="$(cat "$PID_FILE" 2>/dev/null || true)"
fi

if [ -z "$PID" ] && command -v netstat >/dev/null 2>&1; then
  PID="$(netstat -ano 2>/dev/null | grep -E "[:.]${PORT}[[:space:]].*LISTENING" | awk '{print $NF}' | head -1 || true)"
fi

if [ -z "$PID" ]; then
  echo "[stop] 未发现运行中的实例（端口 $PORT 空闲）"
  rm -f "$PID_FILE"
  exit 0
fi

if ! kill -0 "$PID" 2>/dev/null; then
  echo "[stop] pid=$PID 已不存在，清理 pid 文件"
  rm -f "$PID_FILE"
  exit 0
fi

echo "[stop] 停止 pid=$PID …"
kill "$PID" 2>/dev/null || true
for i in $(seq 1 15); do
  if ! kill -0 "$PID" 2>/dev/null; then
    rm -f "$PID_FILE"
    echo "[stop] 已停止"
    exit 0
  fi
  sleep 1
done

echo "[stop] 优雅停止超时，强制结束 pid=$PID"
kill -9 "$PID" 2>/dev/null || true
rm -f "$PID_FILE"
echo "[stop] 已强制停止"
