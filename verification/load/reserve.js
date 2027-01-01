// 예약 동시성 부하 테스트 (k6 v1·v2 공통)
// - setup에서 회원을 미리 로그인해 세션과 CSRF 토큰을 받아 둠
// - VU 하나가 회원 한 명. 모두 같은 시각에 예약 요청을 보냄
// - 결과 판정은 HTTP 응답이 아니라 run.sh가 DB를 보고 함

import http from 'k6/http';
import exec from 'k6/execution';
import { sleep } from 'k6';
import { Trend, Counter } from 'k6/metrics';

const BASE = __ENV.BASE_URL;                  // 예: http://127.0.0.1:18080
const SCENARIO = Number(__ENV.SCENARIO || '1');
const START = __ENV.START_DATE;               // 시작일 (오늘 + 5일, 한국 날짜)
const PASSWORD = __ENV.LOAD_PASSWORD;         // 실행마다 새로 만든 값. 파일에 남기지 않음
const OWNER_RES_ID = __ENV.OWNER_RES_ID;      // 시나리오 3에서 주인이 취소할 예약 번호
const SUMMARY_FILE = __ENV.SUMMARY_FILE;      // 요약 JSON을 쓸 경로
const MEMBERS = 100;
const OWNER = 'load101';
const ADDRESS = '제주특별자치도 서귀포시 가가로 14';

// 예약 POST 응답 시간 (이 요청만 셈)
const reserveMs = new Trend('reserve_ms', true);
const success = new Counter('success');       // 예약 완료 페이지로 이동
const rejected = new Counter('rejected');     // 규칙에 따른 거절 (주문 페이지로 되돌아감)
const error = new Counter('error');           // 그 밖의 응답 (5xx, 로그인 풀림 등)
const ownerRedirect = new Counter('owner_cancel_redirect');
const ownerError = new Counter('owner_cancel_error');

export const options = {
    setupTimeout: '300s',
    scenarios: {
        racers: {
            executor: 'per-vu-iterations',
            vus: MEMBERS,
            iterations: 1,
            maxDuration: '120s',
        },
        // 시나리오 3에서만 주인의 취소 요청을 하나 더 보냄
        ...(SCENARIO === 3 ? {
            owner: {
                executor: 'per-vu-iterations',
                vus: 1,
                iterations: 1,
                maxDuration: '120s',
                exec: 'ownerCancel',
            },
        } : {}),
    },
};

// 회원 번호(1~100)에 맞는 상품 번호. 시나리오 2는 10개 상품에 고르게 나눔
function itemOf(n) {
    return SCENARIO === 2 ? (n % 10) + 1 : 1;
}

// 회원 번호에 맞는 연락처 (seed.sql과 같은 규칙)
function phoneOf(n) {
    return `010-7000-${String(n).padStart(4, '0')}`;
}

// 화면의 _csrf 숨김 입력값
function csrfOf(body) {
    const m = body.match(/name="_csrf"[^>]*value="([^"]+)"/)
        || body.match(/value="([^"]+)"[^>]*name="_csrf"/);
    return m ? m[1] : null;
}

// 쿠키 묶음({이름: 값})으로 바꿈. 라운드 안에서 VU가 그대로 씀
function flatCookies(jar) {
    const out = {};
    const map = jar.cookiesForURL(BASE);
    for (const k of Object.keys(map)) {
        out[k] = Array.isArray(map[k]) ? map[k][0] : map[k];
    }
    return out;
}

// 로그인 후 지정한 화면을 열어 CSRF 토큰을 받음
function loginMember(username, page) {
    const jar = new http.CookieJar();
    const form = http.get(`${BASE}/login`, { jar, redirects: 0 });
    const loginToken = csrfOf(form.body || '');
    if (!loginToken) throw new Error(`로그인 화면 토큰 없음: ${username}`);

    const r = http.post(`${BASE}/login`,
        { username: username, password: PASSWORD, _csrf: loginToken },
        { jar, redirects: 0 });
    if (r.status !== 302 || String(r.headers.Location || '').includes('error')) {
        throw new Error(`로그인 실패: ${username} (status ${r.status})`);
    }

    const p = http.get(`${BASE}${page}`, { jar, redirects: 0 });
    const csrf = csrfOf(p.body || '');
    if (p.status !== 200 || !csrf) throw new Error(`화면 토큰 없음: ${username} (status ${p.status})`);
    return { cookies: flatCookies(jar), csrf: csrf };
}

// 같은 시각에 맞춰 출발하도록 기다림
function waitUntil(t) {
    const d = t - Date.now();
    if (d > 0) sleep(d / 1000);
}

// 세션 쿠키를 이 VU의 쿠키 저장소에 넣음
function useSession(cookies) {
    const jar = http.cookieJar();
    for (const k of Object.keys(cookies)) {
        jar.set(BASE, k, cookies[k]);
    }
}

export function setup() {
    const members = [];
    for (let n = 1; n <= MEMBERS; n++) {
        const username = `load${String(n).padStart(3, '0')}`;
        members.push(loginMember(username, `/order/detail/${itemOf(n)}?startDate=${START}`));
    }

    // 워밍업: 주문 화면을 몇 번 더 열어 둠
    for (let i = 0; i < 5; i++) {
        http.get(`${BASE}/order/detail/1?startDate=${START}`, {
            cookies: members[0].cookies,
            redirects: 0,
            tags: { name: 'warmup' },
        });
    }

    let owner = null;
    if (SCENARIO === 3) {
        owner = loginMember(OWNER, '/user/reservations');
    }

    // 모두 이 시각에 출발. 로그인이 끝난 뒤로 잡아 setup 시간과 겹치지 않게 함
    return { members: members, owner: owner, startAt: Date.now() + 2000 };
}

// 회원 한 명의 예약 요청
export default function (data) {
    // - 시나리오 안에서 반복마다 겹치지 않는 번호(0~99). VU 번호는 시나리오를 넘어 섞여서 쓰지 않음
    const n = exec.scenario.iterationInInstance + 1;
    const m = data.members[n - 1];
    if (!m) throw new Error(`회원 번호 범위 밖: ${n}`);
    useSession(m.cookies);
    waitUntil(data.startAt);

    const res = http.post(`${BASE}/order/complete/${itemOf(n)}`, {
        phoneNum: phoneOf(n),
        zipcode: '63534',
        address: ADDRESS,
        addressDetail: '101호',
        startDate: START,
        _csrf: m.csrf,
    }, { redirects: 0, tags: { name: 'reserve' } });

    reserveMs.add(res.timings.duration);
    const loc = String(res.headers.Location || '');
    if (res.status === 302 && loc.includes('/order/complete/')) {
        success.add(1);
    } else if (res.status === 302 && (loc.includes('/order/detail/') || loc.includes('/item/detail/'))) {
        rejected.add(1);
    } else {
        error.add(1);
    }
}

// 시나리오 3: 주인이 같은 시각에 자기 예약을 취소
export function ownerCancel(data) {
    useSession(data.owner.cookies);
    waitUntil(data.startAt);

    const res = http.post(`${BASE}/user/reservations/${OWNER_RES_ID}/cancel`,
        { _csrf: data.owner.csrf },
        { redirects: 0, tags: { name: 'owner_cancel' } });
    if (res.status === 302 && String(res.headers.Location || '').includes('/user/reservations')) {
        ownerRedirect.add(1);
    } else {
        ownerError.add(1);
    }
}

// 요약을 JSON 파일로 씀. run.sh가 이 파일을 읽음
export function handleSummary(data) {
    const m = data.metrics;
    const val = (name, key) => (m[name] && m[name].values ? m[name].values[key] : null);
    const cnt = (name) => (m[name] && m[name].values ? m[name].values.count : 0);
    const success_n = cnt('success');
    const rejected_n = cnt('rejected');
    const error_n = cnt('error');
    const out = {
        scenario: SCENARIO,
        // 예약 요청 수 = 성공 + 거절 + 오류 (Trend에는 count가 없어서 합산)
        reserve_count: success_n + rejected_n + error_n,
        med: val('reserve_ms', 'med'),
        p95: val('reserve_ms', 'p(95)'),
        max: val('reserve_ms', 'max'),
        success: success_n,
        rejected: rejected_n,
        error: error_n,
        owner_cancel_redirect: cnt('owner_cancel_redirect'),
        owner_cancel_error: cnt('owner_cancel_error'),
    };
    return {
        [SUMMARY_FILE]: JSON.stringify(out, null, 2),
        stdout: 'k6 요약 저장 완료\n',
    };
}
