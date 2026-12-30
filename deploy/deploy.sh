#!/usr/bin/env bash
# - 현재 폴더의 코드를 배포. 새 버전이 정상으로 뜨지 않으면 이전 버전으로 되돌림
source "$(dirname "$0")/common.sh"

previous="$CURRENT"
next="$(git rev-parse --short=12 HEAD)"

[ -z "$previous" ] || ./backup.sh
WEARUP_TAG="$next" compose build --pull app

if WEARUP_TAG="$next" compose up -d --wait --wait-timeout 240; then
    echo "$next" > .current
    # - Caddyfile을 바꿨을 때도 적용되도록 프록시를 다시 만듦
    WEARUP_TAG="$next" compose up -d --no-deps --force-recreate proxy
    echo "배포 완료: $next"
    exit 0
fi

WEARUP_TAG="$next" compose logs --tail 80 app >&2 || true
if [ -n "$previous" ] && [ "$previous" != "$next" ]; then
    WEARUP_TAG="$previous" compose up -d --wait --wait-timeout 240
    echo "새 버전이 정상으로 실행되지 않아 이전 버전($previous)으로 되돌렸습니다." >&2
fi
exit 1
