#!/usr/bin/env bash
# 예약 동시성 부하 테스트 실행. 사용법은 README.md 참고
# 사용: LOAD_DB_HOST=127.0.0.1 LOAD_DB_PORT=3306 LOAD_DB_USER=.. LOAD_DB_PASSWORD=.. ./verification/load/run.sh [라운드=5]
set -euo pipefail

ROUNDS="${1:-5}"
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
cd "$ROOT"

# 필수 접속 정보. 비밀번호는 빈 값(루트 무암호)도 허용하므로 unset만 막음
: "${LOAD_DB_HOST:?LOAD_DB_HOST 를 지정하세요}"
: "${LOAD_DB_PORT:?LOAD_DB_PORT 를 지정하세요}"
: "${LOAD_DB_USER:?LOAD_DB_USER 를 지정하세요}"
: "${LOAD_DB_PASSWORD?LOAD_DB_PASSWORD 를 지정하세요 (없으면 빈 값)}"

K6="${K6:-k6}"
JAR="${JAR:-build/libs/WEARUP-0.0.1.jar}"
APP_PORT="${APP_PORT:-18080}"
LOAD_OUT="${LOAD_OUT:-build/load-result.md}"
EXPECT_FAIL="${EXPECT_FAIL:-0}"

DB="wearup_load"           # 이 DB만 지우고 다시 만듦
BASE="http://127.0.0.1:${APP_PORT}"
HERE="$ROOT/verification/load"

if ! [[ "$ROUNDS" =~ ^[1-9][0-9]*$ ]]; then
    echo "라운드 수는 1 이상의 정수여야 합니다: $ROUNDS" >&2
    exit 1
fi

for t in "$K6" htpasswd openssl mysql java curl python3; do
    command -v "$t" >/dev/null 2>&1 || { echo "도구가 없습니다: $t" >&2; exit 1; }
done
[ -f "$JAR" ] || { echo "jar가 없습니다: $JAR (bash gradlew bootJar -q -x test 로 빌드)" >&2; exit 1; }

# 오늘(한국 날짜)과 시작일 = 오늘 + 5일. 주문 화면이 고르는 날짜와 같은 기준
TODAY="$(TZ=Asia/Seoul date +%F)"
START="$(TZ=Asia/Seoul date -d '+5 days' +%F)"

# 임시 작업 폴더 (앱 로그, k6 요약). 비밀번호는 저장하지 않음
WORK="$(mktemp -d /tmp/wearup-load.XXXXXX)"
APP_PID=""
DL_TURN_OFF=0   # 시작 전 꺼져 있었던 교착 카운터만 끝날 때 다시 끔
ROWS=()
OK_ALL=1

# DB 접속 도구. 비밀번호는 환경 변수로만 넘김
dbadmin() { MYSQL_PWD="$LOAD_DB_PASSWORD" mysql -h "$LOAD_DB_HOST" -P "$LOAD_DB_PORT" -u "$LOAD_DB_USER" "$@"; }
dbq() { dbadmin -D "$DB" -N -B "$@"; }

# 데드락 카운터 읽기. 실패하면 빈 값
dl_read() {
    dbadmin -N -B -e "SELECT count FROM information_schema.INNODB_METRICS WHERE name='lock_deadlocks'" 2>/dev/null || true
}

# 요약 JSON을 탭으로 나눠 읽음 (python3 -I: 현재 폴더의 모듈을 읽지 않음)
parse_summary() {
    python3 -I -c '
import json, sys
d = json.load(open(sys.argv[1]))
def f(v):
    return "-" if v is None else "%.2f" % v
def i(v):
    return str(int(v or 0))
print("\t".join([i(d.get("reserve_count")), i(d.get("success")), i(d.get("rejected")), i(d.get("error")),
                 f(d.get("med")), f(d.get("p95")), f(d.get("max")),
                 i(d.get("owner_cancel_redirect")), i(d.get("owner_cancel_error"))]))
' "$1"
}

# 겹침 검사: 막힌 기간(시작일~정비 끝)이 서로 겹치는 활성 예약 쌍
OVERLAP_SQL="SELECT COUNT(*) FROM Reservation a JOIN Reservation b
  ON a.item_id = b.item_id AND a.id < b.id
 AND a.status IN ('HELD','CONFIRMED') AND b.status IN ('HELD','CONFIRMED')
 AND a.start_date <= b.blocked_until AND b.start_date <= a.blocked_until"

# DB 결과 판정. 결과는 OK(1/0), DETAIL, BOOK 변수에 담음
check_db() {
    local s="$1" conf1 conf_items max_item held_w wl_off conf_all owner_cx
    BOOK="$(dbq -e "SELECT COUNT(*) FROM Reservation WHERE status IN ('HELD','CONFIRMED')")"
    OVERLAP="$(dbq -e "$OVERLAP_SQL")"
    OK=1
    DETAIL=""
    case "$s" in
        1)
            conf1="$(dbq -e "SELECT COUNT(*) FROM Reservation WHERE item_id=1 AND start_date='$START' AND status='CONFIRMED'")"
            DETAIL="새 예약 ${BOOK}건, 1번 상품 확정 ${conf1}건, 겹침 ${OVERLAP}건 (기대 1, 1, 0)"
            { [ "$BOOK" = 1 ] && [ "$conf1" = 1 ] && [ "$OVERLAP" = 0 ]; } || OK=0
            ;;
        2)
            conf_items="$(dbq -e "SELECT COUNT(DISTINCT item_id) FROM Reservation WHERE status='CONFIRMED' AND start_date='$START'")"
            max_item="$(dbq -e "SELECT COALESCE(MAX(c), 0) FROM (SELECT COUNT(*) c FROM Reservation WHERE status='CONFIRMED' AND start_date='$START' GROUP BY item_id) t")"
            DETAIL="새 예약 ${BOOK}건, 확정 상품 ${conf_items}개, 상품당 최대 ${max_item}건, 겹침 ${OVERLAP}건 (기대 10, 10, 1, 0)"
            { [ "$BOOK" = 10 ] && [ "$conf_items" = 10 ] && [ "$max_item" = 1 ] && [ "$OVERLAP" = 0 ]; } || OK=0
            ;;
        3)
            held_w="$(dbq -e "SELECT COUNT(*) FROM Reservation r JOIN User u ON u.id = r.user_id WHERE u.username='load102' AND r.item_id=1 AND r.start_date='$START' AND r.status='HELD'")"
            wl_off="$(dbq -e "SELECT COUNT(*) FROM Waitlist w JOIN User u ON u.id = w.user_id WHERE u.username='load102' AND w.item_id=1 AND w.start_date='$START' AND w.status='OFFERED'")"
            conf_all="$(dbq -e "SELECT COUNT(*) FROM Reservation WHERE status='CONFIRMED'")"
            owner_cx="$(dbq -e "SELECT COUNT(*) FROM Reservation r JOIN User u ON u.id = r.user_id WHERE u.username='load101' AND r.status='CANCELLED' AND r.cancel_reason='USER'")"
            DETAIL="대기자 보류 ${held_w}건, 대기 OFFERED ${wl_off}건, 신규 확정 ${conf_all}건, 주인 예약 취소 ${owner_cx}건, 새 예약 ${BOOK}건, 겹침 ${OVERLAP}건 (기대 1, 1, 0, 1, 1, 0)"
            { [ "$held_w" = 1 ] && [ "$wl_off" = 1 ] && [ "$conf_all" = 0 ] && [ "$owner_cx" = 1 ] \
                && [ "$BOOK" = 1 ] && [ "$OVERLAP" = 0 ]; } || OK=0
            ;;
    esac
}

scenario_name() {
    case "$1" in
        1) echo "1 같은 상품·같은 날" ;;
        2) echo "2 10개 상품 분산" ;;
        3) echo "3 주인 취소와 대기 승계" ;;
    esac
}

# 결과 표를 출력하고 파일로 씀. 중간에 멈춰도 지금까지 결과를 남김
write_results() {
    mkdir -p "$(dirname "$LOAD_OUT")"
    {
        echo "# 예약 부하 테스트 결과"
        echo
        echo "- 실행 시각: $(date '+%F %T %Z')"
        echo "- 라운드 수: $ROUNDS, 시작일: $START, 앱 포트: $APP_PORT"
        echo "- 앱 JAR: $JAR"
        echo "- 교착 카운터: information_schema.INNODB_METRICS 의 lock_deadlocks 차이"
        echo
        echo "| 시나리오 | 라운드 | 새 예약(DB) | 성공 | 거절 | 오류 | 중앙값(ms) | p95(ms) | 최대(ms) | 교착 | DB 검사 | 비고 |"
        echo "|---|---|---|---|---|---|---|---|---|---|---|---|"
        if [ "${#ROWS[@]}" -gt 0 ]; then
            printf '%s\n' "${ROWS[@]}"
        fi
    } > "$LOAD_OUT"
    cat "$LOAD_OUT"
    echo
    echo "결과 파일: $LOAD_OUT"
    echo "작업 폴더(앱 로그, k6 로그): $WORK"
}

on_exit() {
    local rc=$?
    if [ -n "$APP_PID" ]; then
        kill "$APP_PID" 2>/dev/null || true
        wait "$APP_PID" 2>/dev/null || true
    fi
    if [ "$DL_TURN_OFF" = 1 ]; then
        dbadmin -e "SET GLOBAL innodb_monitor_disable = 'lock_deadlocks'" >/dev/null 2>&1 || true
    fi
    if [ "${#ROWS[@]}" -gt 0 ]; then
        write_results
    fi
    exit "$rc"
}
trap on_exit EXIT

echo "[1/5] 도구와 날짜 확인: 오늘 $TODAY, 시작일 $START"

if curl -s -o /dev/null --max-time 2 "$BASE/"; then
    echo "포트 $APP_PORT 를 이미 다른 프로그램이 쓰고 있습니다" >&2
    exit 1
fi

echo "[2/5] DB 초기화: $DB 만 지우고 다시 만듦"
dbadmin -e "DROP DATABASE IF EXISTS $DB; CREATE DATABASE $DB DEFAULT CHARACTER SET utf8mb4;"
dbadmin -D "$DB" < "$ROOT/ERD/wearup_ddl.sql"

# 실행마다 새 비밀번호. 해시만 DB에 넣고 값은 출력하지 않음
PW="$(openssl rand -hex 12)"
HASH="$(printf '%s' "$PW" | htpasswd -niBC 4 load | cut -d: -f2)"
dbadmin -D "$DB" --init-command="SET @load_hash='$HASH', @paid_day='$TODAY';" < "$HERE/seed.sql"
HASH=""
MEMBERS="$(dbq -e "SELECT COUNT(*) FROM User WHERE username LIKE 'load%'")"
ITEMS="$(dbq -e "SELECT COUNT(*) FROM Item WHERE brand_id = 1 AND is_exist = TRUE")"
[ "$MEMBERS" = 102 ] && [ "$ITEMS" = 10 ] || { echo "시드 확인 실패: 회원 $MEMBERS, 상품 $ITEMS" >&2; exit 1; }

echo "[3/5] 앱 시작 (포트 $APP_PORT)"
DB_HOST="$LOAD_DB_HOST" DB_PORT="$LOAD_DB_PORT" MYSQL_DATABASE="$DB" \
MYSQL_USER="$LOAD_DB_USER" MYSQL_PASSWORD="$LOAD_DB_PASSWORD" \
SPRING_PROFILES_ACTIVE=local APP_BASE_URL="$BASE" \
    java -jar "$JAR" --server.port="$APP_PORT" > "$WORK/app.log" 2>&1 &
APP_PID=$!

for _ in $(seq 1 120); do
    if curl -fsS "$BASE/actuator/health" >/dev/null 2>&1; then break; fi
    if ! kill -0 "$APP_PID" 2>/dev/null; then
        echo "앱이 시작 중 종료되었습니다. 로그: $WORK/app.log" >&2
        exit 1
    fi
    sleep 1
done
curl -fsS -o /dev/null "$BASE/login" || { echo "첫 화면 응답 없음. 로그: $WORK/app.log" >&2; exit 1; }

# 데드락 카운터 켜기. 원래 꺼져 있었으면 끝날 때 끔. 권한이 없으면 확인 못 함으로 표시
DL_OK=1
DL_STATUS="$(dbadmin -N -B -e "SELECT STATUS FROM information_schema.INNODB_METRICS WHERE name='lock_deadlocks'" 2>/dev/null || true)"
if dbadmin -e "SET GLOBAL innodb_monitor_enable = 'lock_deadlocks'" >/dev/null 2>&1; then
    if [ "$DL_STATUS" = disabled ]; then DL_TURN_OFF=1; fi
else
    DL_OK=0
fi

echo "[4/5] 시나리오별 실행: 라운드 $ROUNDS"
for S in 1 2 3; do
    for R in $(seq 1 "$ROUNDS"); do
        echo "--- 시나리오 $S, 라운드 $R"
        dbq --init-command="SET @scenario=$S, @start_date='$START';" < "$HERE/reset.sql"

        OWNER_ID=""
        if [ "$S" = 3 ]; then
            OWNER_ID="$(dbq -e "SELECT r.id FROM Reservation r JOIN User u ON u.id = r.user_id WHERE u.username='load101' AND r.item_id=1 AND r.start_date='$START' AND r.status='CONFIRMED'")"
            [ -n "$OWNER_ID" ] || { echo "주인 예약 준비 실패" >&2; exit 1; }
        fi

        DL_BEFORE=""
        if [ "$DL_OK" = 1 ]; then DL_BEFORE="$(dl_read)"; fi

        SUM="$WORK/summary-s${S}-r${R}.json"
        LOG="$WORK/k6-s${S}-r${R}.log"
        # K6_NO_USAGE_REPORT: 외부 통계 서버로 보내지 않음 (망 차단 환경에서 실패 로그가 남는 것을 막음)
        if ! env K6_NO_USAGE_REPORT=true LOAD_PASSWORD="$PW" BASE_URL="$BASE" START_DATE="$START" SCENARIO="$S" \
                OWNER_RES_ID="$OWNER_ID" SUMMARY_FILE="$SUM" \
                "$K6" run --no-color --quiet "$HERE/reserve.js" > "$LOG" 2>&1; then
            echo "k6 실행 실패 (시나리오 $S, 라운드 $R). 로그: $LOG" >&2
            exit 1
        fi

        DL_AFTER=""
        if [ "$DL_OK" = 1 ]; then DL_AFTER="$(dl_read)"; fi
        if [[ "$DL_BEFORE" =~ ^[0-9]+$ && "$DL_AFTER" =~ ^[0-9]+$ ]]; then
            DL="$((DL_AFTER - DL_BEFORE))"
        else
            DL="확인 못 함"
        fi

        SUMLINE="$(parse_summary "$SUM")"
        IFS=$'\t' read -r REQ SUCC REJ ERR MED P95 MAX OWN_OK OWN_ERR <<< "$SUMLINE"

        # 측정이 완전하지 않으면 라운드 무효. 스크립트 오류(level=error)나 요청 누락은 DB 결과와 상관없이 실패
        if grep -q 'level=error' "$LOG"; then
            echo "k6 스크립트 오류 로그가 있음 (시나리오 $S, 라운드 $R): $LOG" >&2
            exit 1
        fi
        if [ "$REQ" != 100 ]; then
            echo "예약 요청 수가 100이 아님: $REQ (시나리오 $S, 라운드 $R). 측정 무효" >&2
            exit 1
        fi

        # HTTP 응답이 아니라 DB 상태로 판정
        check_db "$S"
        # 5xx 같은 오류 응답이 있으면 DB가 맞아도 실패로 봄
        if [ "$ERR" != 0 ]; then OK=0; DETAIL="$DETAIL, HTTP 오류 ${ERR}건"; fi

        NOTE="-"
        if [ "$S" = 3 ]; then NOTE="주인 취소 302 ${OWN_OK}건, 그 밖 ${OWN_ERR}건"; fi
        DB_RESULT="통과"
        if [ "$OK" != 1 ]; then
            DB_RESULT="실패: $DETAIL"
            OK_ALL=0
        fi

        ROWS+=("| $(scenario_name "$S") | $R | $BOOK | $SUCC | $REJ | $ERR | $MED | $P95 | $MAX | $DL | $DB_RESULT | $NOTE |")
        echo "    요청 $REQ, 성공 $SUCC, 거절 $REJ, 오류 $ERR, 중앙값 $MED ms, p95 $P95 ms, 최대 $MAX ms, 교착 $DL"
        echo "    DB: $DETAIL"

        if [ "$OK" != 1 ] && [ "$EXPECT_FAIL" != 1 ]; then
            echo "DB 검사 실패 (시나리오 $S, 라운드 $R): $DETAIL" >&2
            echo "앱 로그: $WORK/app.log" >&2
            exit 1
        fi
    done
done

echo "[5/5] 결과 정리"
if [ "$OK_ALL" = 1 ]; then
    echo "모든 라운드의 DB 검사 통과"
else
    echo "일부 라운드 DB 검사 실패 (EXPECT_FAIL=1 이므로 보고만 함)"
fi
exit 0
