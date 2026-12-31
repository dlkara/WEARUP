#!/usr/bin/env bash
# - 사용법: ./restore.sh 20260101-040000
# - 현재 DB와 업로드 이미지를 백업 내용으로 되돌림
source "$(dirname "$0")/common.sh"

backup="$BACKUP_DIR/${1:?되돌릴 백업 이름을 입력하세요. 예: ./restore.sh 20260101-040000}"
[ -f "$backup/db.sql.gz" ] || { echo "백업이 없습니다: $backup" >&2; exit 1; }
[ -n "$CURRENT" ] || { echo "먼저 deploy.sh로 배포해 주세요." >&2; exit 1; }
gzip -t "$backup/db.sql.gz"

read -r -p "현재 데이터가 $1 백업으로 바뀝니다. 계속하려면 '복구'를 입력하세요: " answer
[ "$answer" = "복구" ] || { echo "취소했습니다."; exit 1; }

./backup.sh
compose stop app
gzip -dc "$backup/db.sql.gz" | db mysql ""
if [ -f "$backup/upload.tar.gz" ]; then
    compose run --rm -T --no-deps --entrypoint sh app -c 'find /app/upload -mindepth 1 -delete && tar -C /app/upload -xz' < "$backup/upload.tar.gz"
fi
compose up -d --wait
echo "복구 완료: $1"
