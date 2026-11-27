#!/usr/bin/env bash
# 重启脚本：stop → start
# 运行时选择（内置 JRE 优先、系统 java 兜底）统一由 start.sh 决定，此处不重复判断。
set -euo pipefail

BASE="$(cd "$(dirname "$0")/.." && pwd)"

echo "[restart] 停止现有实例"
"$BASE/scripts/stop.sh"

echo "[restart] 启动新实例"
exec "$BASE/scripts/start.sh" "$@"
