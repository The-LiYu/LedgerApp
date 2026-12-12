#!/usr/bin/env bash
# 记账本 SQLite 每日备份：一致性快照 → 完整性校验 → gzip → 保留最近 N 天
set -euo pipefail

DB=/opt/ledger/data/ledger.db
DIR=/opt/ledger/backup
KEEP_DAYS=14
TS=$(date +%Y%m%d-%H%M%S)

mkdir -p "$DIR"
chmod 750 "$DIR"

if [ ! -s "$DB" ]; then
  echo "[$TS] 跳过：$DB 不存在或为空"
  exit 0
fi

TMP="$DIR/.ledger-$TS.db"
OUT="$DIR/ledger-$TS.db.gz"

# .backup 是 SQLite 自带的在线备份，读写并发时也能拿到一致快照
sqlite3 "$DB" ".backup '$TMP'"

CHECK=$(sqlite3 "$TMP" "PRAGMA integrity_check;")
if [ "$CHECK" != "ok" ]; then
  echo "[$TS] 失败：备份完整性校验不通过（$CHECK），已丢弃 $TMP"
  rm -f "$TMP"
  exit 1
fi

ROWS=$(sqlite3 "$TMP" "SELECT COUNT(*) FROM tx;")
gzip -f "$TMP"
mv -f "$TMP.gz" "$OUT"
chmod 640 "$OUT"

# 只保留最近 KEEP_DAYS 天
find "$DIR" -maxdepth 1 -name 'ledger-*.db.gz' -mtime +"$KEEP_DAYS" -delete

SIZE=$(du -h "$OUT" | cut -f1)
echo "[$TS] ok：$OUT（$SIZE，tx=$ROWS 行）"