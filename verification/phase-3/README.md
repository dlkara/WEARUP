# 3단계 — CSRF와 플랫폼

2단계(PR 5) 위에서 작업했다.

## 수정 내용

| 문제 | 동작 |
|---|---|
| H4 CSRF 비활성화 | 모든 변경 요청에 토큰 필요. 폼은 `th:action`, JS 요청은 `header.js`가 토큰 추가 |
| H11 의존성 노후 | Spring Boot 4.1.4(Security 7.1, Tomcat 11.0.30), MyBatis starter 4.1.0, jsoup 1.24.1, Gradle 8.14.5 |
| 로그인 시도 | 같은 아이디+IP는 10분에 5회, 같은 IP는 50회 실패하면 차단 |
| 비밀번호 | 새 비밀번호는 8자 이상 72바이트 이하. 변경할 때 현재 비밀번호 확인. 회원정보만 고칠 때는 입력하지 않음 |
| CSP | nonce가 있는 스크립트와 우리 서버의 JS만 실행. CDN 파일은 SRI로 변조 확인 |
| 세션 쿠키 | `HttpOnly`, `SameSite=Lax`. HTTPS로 접속하면 `Secure`와 HSTS 적용 |
| 로그아웃·탈퇴 | 로그아웃은 POST 버튼. 탈퇴하면 서버에서 바로 로그아웃 |
| 기타 | 가입 실패 시 비밀번호를 세션에 저장하지 않음. `System.out` 로그 제거 |

## 화면을 추가할 때

- 변경 요청 폼은 `th:action`을 사용한다. 일반 `action`에는 토큰이 붙지 않는다.
- `fetch`로 변경 요청을 보낼 때는 `headers`에 `...csrfHeaders()`를 넣는다.
- 템플릿의 `<script>`에는 `th:nonce="${cspNonce}"`를 붙인다.
- `onclick`, `onsubmit` 속성은 실행되지 않는다. 확인창은 `data-confirm="문구"`, 뒤로 가기는 `data-back`을 사용한다.

## 배포할 때

- 앱은 HTTP 80 포트로 동작하므로 앞단 프록시에서 HTTPS를 처리하고, HTTP는 HTTPS로 넘겨야 한다.
- 프록시는 `X-Forwarded-For`와 `X-Forwarded-Proto`를 직접 설정해야 한다. 앱은 사설 IP에서 온 이 헤더만 믿는다.
- 로그인 시도 횟수는 서버 메모리에 있다. 재시작하면 초기화되고, 서버를 여러 대 쓰면 서버마다 따로 센다.
- 여러 IP로 나누어 한 계정을 공격하는 경우는 막지 못한다.
- 가입 횟수와 비로그인 로고 업로드 횟수는 제한하지 않는다. 프록시에서 제한하는 것을 권장한다.

## 검증 실행

환경 변수와 DB 준비는 `verification/phase-1/README.md`와 같다.

```bash
bash gradlew --init-script verification/phase-a/verification.gradle --init-script verification/phase-1/verification.gradle --init-script verification/phase-2/verification.gradle --init-script verification/phase-3/verification.gradle test
```

결과(MySQL 8.0, JDK 17): 85개 중 84개 통과. 실패 1개는 기존 `WearupApplicationTests.contextLoads`다.

브라우저에서는 댓글 작성·삭제, 구독 선택, 에디터, 상품 이미지 미리보기, 배송 완료, 삭제 확인창, 정지 해제, 관리자 차트, 로그아웃을 확인했다. 주소 검색은 화면이 차단 없이 뜨는 것까지 확인했고 실제 팝업에서 주소를 고르는 것은 확인하지 못했다. 카카오·네이버 실제 로그인도 확인하지 못했다.
