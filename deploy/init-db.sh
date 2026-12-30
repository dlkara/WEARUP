#!/usr/bin/env bash
# - 비어 있는 DB에 테이블과 권한·요금제 기준 데이터 생성. 처음 한 번만 실행
source "$(dirname "$0")/common.sh"

# - 스키마 파일은 기존 테이블을 지우므로 테이블이 하나라도 있으면 중단
tables="$(echo 'SHOW TABLES' | db mysql "--batch --skip-column-names")"
[ -z "$tables" ] || { echo "이미 테이블이 있어 중단했습니다. 기존 DB에는 ERD/migration의 SQL을 사용하세요." >&2; exit 1; }
cat ../ERD/wearup_ddl.sql <(echo) ../docker/mysql/02-reference-data.sql | db mysql ""
echo "DB 준비 완료"
