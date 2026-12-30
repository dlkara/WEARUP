# - 다른 스크립트에서 불러 쓰는 공통 부분
set -euo pipefail
umask 077
cd "$(dirname "${BASH_SOURCE[0]}")"
[ -f .env.prod ] || { echo "deploy/.env.prod가 없습니다. .env.prod.example을 복사해 채워 주세요." >&2; exit 1; }

CURRENT="$(cat .current 2>/dev/null || true)"
export WEARUP_TAG="${CURRENT:-none}"
BACKUP_DIR="${BACKUP_DIR:-$PWD/backups}"

compose() { docker compose --env-file .env.prod -f compose.yml "$@"; }
# - 비밀번호가 명령 목록에 보이지 않도록 컨테이너 안의 환경 변수로 전달
db() { compose --profile tool run --rm -T db-tool "MYSQL_PWD=\"\$RDS_PASSWORD\" $1 --host=\"\$RDS_HOSTNAME\" --port=\"\$RDS_PORT\" --user=\"\$RDS_USERNAME\" --default-character-set=utf8mb4 $2 \"\$RDS_DB_NAME\""; }
