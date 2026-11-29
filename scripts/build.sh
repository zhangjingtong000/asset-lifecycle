#!/usr/bin/env bash
# 一次构建：前端 web → server/src/main/resources/static → 后端单 jar
# 仓库不提交前端产物，干净 clone 后先跑本脚本，`scripts/start.sh` 才会找到 jar。
# 用法：scripts/build.sh [maven 参数...]
# Maven：默认用仓库自带的 server/mvnw（无需预装 Maven）；设置 MVN 可指向其他 mvn。
set -euo pipefail

BASE="$(cd "$(dirname "$0")/.." && pwd)"
MVN="${MVN:-}"
STATIC="$BASE/server/src/main/resources/static"

echo "[build] 1/3 构建前端"
cd "$BASE/web"
if [ ! -d node_modules ]; then npm ci; fi
npm run build

echo "[build] 2/3 复制前端产物到 $STATIC"
rm -rf "$STATIC"
mkdir -p "$STATIC"
cp -r "$BASE/web/dist/." "$STATIC/"

echo "[build] 3/3 打包后端（跳过测试）"
cd "$BASE/server"
if [ -n "$MVN" ]; then
  "$MVN" -B -DskipTests "$@" package
else
  bash ./mvnw -B -DskipTests "$@" package
fi

echo "[build] 完成：server/target/asset-management-1.0.0.jar"
