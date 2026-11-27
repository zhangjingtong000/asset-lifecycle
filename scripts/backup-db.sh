#!/usr/bin/env bash
# 数据库备份脚本：H2（文件库复制） / MySQL（mysqldump）
#
# H2 模式（默认）：停服或热备时复制 server/data 目录到 backups/时间戳/
# MySQL 模式：设置 MYSQL_HOST/USER/PASSWORD/DB 后执行 mysqldump 逻辑备份
#
# 用法：
#   scripts/backup-db.sh                 # 自动识别：有 server/data 即 H2 备份
#   DB_MODE=mysql scripts/backup-db.sh   # 强制 MySQL 备份
#
# 保留策略：默认保留最近 7 份（KEEP 可覆盖）
set -euo pipefail

BASE="$(cd "$(dirname "$0")/.." && pwd)"
DATA_DIR="${ASSET_DATA_DIR:-$BASE/server/data}"
BACKUP_ROOT="${ASSET_BACKUP_DIR:-$BASE/backups}"
KEEP="${KEEP:-7}"
STAMP="$(date +%Y%m%d-%H%M%S)"
DB_MODE="${DB_MODE:-auto}"

if [ "$DB_MODE" = "auto" ]; then
  if [ -d "$DATA_DIR" ]; then DB_MODE="h2"; else DB_MODE="mysql"; fi
fi

mkdir -p "$BACKUP_ROOT"

if [ "$DB_MODE" = "h2" ]; then
  if [ ! -d "$DATA_DIR" ]; then
    echo "[backup] H2 数据目录不存在：$DATA_DIR" >&2
    exit 1
  fi
  TARGET="$BACKUP_ROOT/h2-$STAMP"
  mkdir -p "$TARGET"
  # 优先使用 H2 自带的在线备份能力；这里采用文件级复制（简单可靠，配合停服最稳）
  cp -r "$DATA_DIR/." "$TARGET/"
  echo "[backup] H2 备份完成：$TARGET"
  echo "[backup] 提示：文件级复制建议在停服后执行（scripts/stop.sh → backup → start），热备期间写入可能丢失最后几秒。"
  # 记录一份校验和，恢复时可校验完整性
  (cd "$TARGET" && find . -type f -exec shasum -a 256 {} \; > SHA256SUMS 2>/dev/null || true)
  ls -1dt "$BACKUP_ROOT"/h2-* 2>/dev/null | tail -n +$((KEEP + 1)) | while read -r old; do
    echo "[backup] 清理过期备份：$old"
    rm -rf "$old"
  done
  exit 0
fi

: "${MYSQL_HOST:=localhost}"
: "${MYSQL_PORT:=3306}"
: "${MYSQL_DB:=asset_mgmt}"
: "${MYSQL_USER:=asset}"
: "${MYSQL_PASSWORD:?MySQL 模式需设置 MYSQL_PASSWORD}"

if ! command -v mysqldump >/dev/null 2>&1; then
  echo "[backup] 未找到 mysqldump。MySQL 部署请安装客户端后执行：" >&2
  echo "  mysqldump -h$MYSQL_HOST -P$MYSQL_PORT -u$MYSQL_USER -p $MYSQL_DB > backup.sql" >&2
  exit 1
fi

OUT="$BACKUP_ROOT/mysql-$MYSQL_DB-$STAMP.sql.gz"
echo "[backup] mysqldump → $OUT"
mysqldump -h"$MYSQL_HOST" -P"$MYSQL_PORT" -u"$MYSQL_USER" -p"$MYSQL_PASSWORD" \
  --single-transaction --routines --triggers "$MYSQL_DB" | gzip > "$OUT"
echo "[backup] MySQL 备份完成：$OUT"

ls -1t "$BACKUP_ROOT"/mysql-*.sql.gz 2>/dev/null | tail -n +$((KEEP + 1)) | while read -r old; do
  echo "[backup] 清理过期备份：$old"
  rm -f "$old"
done
