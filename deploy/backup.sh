#!/usr/bin/env bash
# - DB와 업로드 이미지를 backups 폴더에 저장하고 오래된 백업 삭제
source "$(dirname "$0")/common.sh"

name="$(date +%Y%m%d-%H%M%S)"
work="$BACKUP_DIR/.$name"
mkdir -p "$work"
trap 'rm -rf "$work"' EXIT

db mysqldump "--single-transaction --no-tablespaces --set-gtid-purged=OFF" | gzip > "$work/db.sql.gz"
# - 도중에 끊긴 백업을 정상으로 착각하지 않도록 마지막 줄 확인
gzip -dc "$work/db.sql.gz" | tail -n 1 | grep -q '^-- Dump completed' || { echo "DB 백업이 완전하지 않습니다." >&2; exit 1; }

if [ -n "$CURRENT" ]; then
    compose run --rm -T --no-deps --entrypoint tar app -C /app/upload -cz . > "$work/upload.tar.gz"
    gzip -t "$work/upload.tar.gz"
fi

mv "$work" "$BACKUP_DIR/$name"
find "$BACKUP_DIR" -mindepth 1 -maxdepth 1 -type d -name '20*-*' -mtime "+${BACKUP_KEEP_DAYS:-14}" -exec rm -rf {} +
echo "백업 완료: $BACKUP_DIR/$name"
