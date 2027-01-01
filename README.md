<img src="./docs/banner.png" width="100%" alt="WearUp 배너: 의류 구독과 대여 서비스" />

# WEARUP v2

> 지속 가능한 패션 소비를 위한 의류 구독·렌탈 웹 서비스

팀 프로젝트 [WEARUP](https://github.com/hyoju0104/WEARUP)을 이어받아 개인적으로 개선한 버전입니다.
팀 버전은 2025년에 3명이 만들었습니다. 보안 수정, 대여 규칙, 날짜 예약, 대기열, 운영 기능은 2026년부터 혼자 추가했습니다.

## 직접 개선한 부분

| 영역 | 내용 |
| --- | --- |
| 날짜 예약 | 달력에서 시작일을 고릅니다. 대여 7일과 정비 2일 동안 상품을 막고, 시작 전에는 취소할 수 있으며, 시작일에 자동으로 대여 중으로 바뀝니다. ([7단계 검증](verification/phase-7/README.md)) |
| 대기열 | 찬 날짜에 신청 순서대로 차례를 주며, 차례를 받은 회원은 24시간 안에 수락해야 합니다(시작일 0시를 넘길 수 없습니다). 회원당 대기는 5건까지입니다. |
| 동시성 | 예약·대기·수락은 상품 행을 먼저, 회원 행을 나중에 잠그고, 교착이나 잠금 대기 초과가 나면 트랜잭션을 최대 2번 다시 실행합니다. ([부하 테스트](verification/load/README.md)) |
| 대여·구독·포인트 | 구독 기간은 결제일부터 28일이고, 주간 대여 횟수는 결제일 기준 7일마다 셉니다. 글 작성 포인트는 하루 한 번 500P입니다. ([4단계 검증](verification/phase-4/README.md)) |
| 결제·환급·브랜드 | 결제와 환급은 데모이며 계좌 정보를 받지 않습니다. 브랜드 가입은 관리자가 승인해야 로그인할 수 있습니다. ([5단계 검증](verification/phase-5/README.md)) |
| 계정·권한 | 회원 정보와 댓글, 대여 처리는 권한을 확인하고, 회원·브랜드 아이디 중복을 막습니다. ([1단계 검증](verification/phase-1/README.md)) |
| 업로드·XSS | 실제 이미지 형식만 받고, 저장 파일명은 서버가 만들며, 본문은 저장할 때와 보여줄 때 정화합니다. 파일 5MB, 요청 20MB 한도입니다. ([2단계 검증](verification/phase-2/README.md)) |
| CSRF·보안 설정 | 변경 요청은 모두 CSRF 토큰이 필요하고, 로그인 실패는 10분에 같은 계정·IP 5회, 같은 IP 50회로 제한합니다. Spring Boot 4.1.4로 올렸습니다. ([3단계 검증](verification/phase-3/README.md)) |
| 편의 기능 | 알림(승인·주문·배송·반납·연체), 상품·게시글 검색, 비밀번호 재설정 메일(10분 동안 한 번 사용), 목록 썸네일(긴 변 640px)을 추가했습니다. ([6단계 검증](verification/phase-6/README.md)) |
| 운영 | Docker Compose와 Caddy(HTTPS)로 배포하고, DB와 업로드 파일을 백업·복원하며, 서버 안에서 `/actuator/health`로 상태를 확인합니다(외부에는 열지 않음). ([배포 안내](docs/deploy.md)) |

## 동시 예약 처리와 측정

예약 한 건은 다음 순서로 처리합니다. 상품 행을 `FOR UPDATE`로 잠근 뒤 회원 행을 잠그고, 다른 예약과 겹치는지 다시 확인한 다음 저장합니다. 예약을 취소하면 같은 트랜잭션에서 다음 대기자에게 차례를 줍니다.

회원 100명이 동시에 요청하는 상황을 5라운드씩 측정했습니다. 값은 5라운드의 최소–최대입니다. "잠금 없음"은 사본에서 `FOR UPDATE`만 뺀 비교용 빌드입니다.

| 시나리오 | 잠금 있음: 만들어진 예약 | 잠금 있음: p95(ms) | 잠금 없음: 만들어진 예약 | 잠금 없음: p95(ms) |
| --- | --- | --- | --- | --- |
| 1 같은 상품·같은 날 | 1 | 275.75–528.34 | 4–10 (중복 예약) | 157.86–434.60 |
| 2 10개 상품 분산 | 10 | 142.57–163.60 | 14–17 (중복 예약) | 144.43–158.49 |

잠금이 있을 때는 5라운드 모두 중복 예약이 없었고, 교착도 0건이었습니다. 대신 같은 상품에 몰리면 응답이 더 느립니다.

시나리오 3(예약 취소 순간 100명이 예약)은 대기자가 5라운드 모두 자리를 받았습니다. 잠금을 빼도 결과가 같아서, 이 측정만으로는 이 시나리오에 잠금이 필요한지 알 수 없습니다. 대기 순서는 [WaitlistTest](verification/phase-7/src/test/java/com/lec/spring/phase7/WaitlistTest.java)로 확인합니다.

측정 환경은 2027-01-01, CPU 4코어, RAM 15 GiB, MySQL 8.0.46, k6 v2.0.0이며 앱·DB·k6가 한 대 머신에서 돌았습니다. 자세한 내용은 [부하 테스트 안내](verification/load/README.md)에 있습니다.

## 주요 기능

| 영역 | 기능 |
| --- | --- |
| 회원 | 회원가입, 네이버·카카오 로그인, 마이페이지, 구독 시작(데모), 포인트와 환급 신청(데모), 비밀번호 찾기 |
| 예약·대기 | 달력에서 날짜 선택 예약, 찬 날짜 대기 신청, 차례 수락·거절, 예약 취소 |
| 브랜드 | 상품 등록·수정, 대여 중지, 대여 목록, 배송 처리, 예약 목록 |
| 커뮤니티 | 게시글·첨부파일·댓글, 하루 한 번 포인트 적립 |
| 알림·검색 | 알림 목록, 상품·게시글 검색 |
| 관리자 | 매출 조회(데모 결제 기준), 회원 관리와 정지 해제, 환급 처리, 브랜드 승인 |

## Tech Stack

| Category | Stack |
| --- | --- |
| Backend | `Java 17` `Spring Boot 4.1.4` `Spring Security` `MyBatis Spring Boot Starter 4.1.0` `Spring Mail` |
| Frontend | `Thymeleaf` `JavaScript` `jQuery` `Bootstrap` |
| Database | `MySQL 8.0`(CI) `MySQL 8.4`(로컬 Docker) `AWS RDS`(운영 설정 기준) |
| Auth | `Spring Security` `OAuth2 Client`(네이버·카카오) |
| Infra | `Docker` `Docker Compose` `Caddy` `AWS EC2` |
| CI/CD | `GitHub Actions`(테스트 자동, 배포는 수동 실행) `Dependabot` |
| Test | `JUnit 5` `k6 v2.0.0`(부하 테스트) |
| Build | `Gradle 8.14.5` |

## 구조

```text
Browser
  │ HTTPS
  ▼
Caddy (자동 HTTPS)
  │
  ▼
Spring Boot 앱 (Docker)
  ├─ 회원·브랜드·관리자 화면
  ├─ 예약·대기·대여 (스케줄러: 매분 배정과 대여 시작, 매시 연체 확인)
  ├─ 알림·메일
  ├─ MyBatis ──▶ MySQL
  └─ 업로드 파일 (Docker 볼륨)
```

## ERD

![WEARUP ERD](./ERD/wearup.png)

그림의 원본은 [`/ERD/wearup.mmd`](./ERD/wearup.mmd), 실제 테이블 정의는 [`/ERD/wearup_ddl.sql`](./ERD/wearup_ddl.sql)에서 확인할 수 있습니다.

## 실행

```bash
bash gradlew build   # 컴파일, 기본 테스트(DB 없이 통과), jar 생성
```

로컬에서는 Docker로 앱과 MySQL을 함께 실행합니다. 자세한 절차는 [로컬 Docker 실행 안내](docs/local-docker.md)를 참고하세요.

```bash
cp .env.local.example .env.local   # MYSQL_PASSWORD, MYSQL_ROOT_PASSWORD 입력
docker compose --env-file .env.local -f compose.local.yml up --build -d --wait
```

브라우저에서 `http://localhost:8080`으로 접속합니다. 운영 서버 배포와 백업은 [배포 안내](docs/deploy.md)에 있습니다.

## 테스트

```bash
args=(); for file in verification/*/verification.gradle; do args+=(--init-script "$file"); done
bash gradlew "${args[@]}" test
```

- GitHub Actions `test` 워크플로는 PR과 `main` 푸시마다 MySQL 8.0 컨테이너에서 위 명령을 실행합니다. 전체 테스트는 246개입니다.
- 검증 테스트는 기본 빌드에 들어가지 않고 `verification/*/verification.gradle`을 넘겼을 때만 실행됩니다. DB 접속 값은 [1단계 검증](verification/phase-1/README.md)을 참고하세요.
- `bash gradlew build`는 기본 테스트 `WearupApplicationTests`(컨텍스트 로드)만 실행합니다.

## Demo

[팀 버전 시연 영상](https://youtu.be/tbd1ADUvrsg?t=91) (예약·대기 기능은 나오지 않습니다)

## 팀 버전 (2025)

| Member | Main Contribution |
| --- | --- |
| 안주경 | 사용자 기능, OAuth2, 마이페이지, 결제·포인트, UI |
| **이현정** | 피드, 관리자 기능, 접근 제어, 주소 API, AWS 배포·문서 관리 |
| 최해훈 | 브랜드·상품, 대여·반납, 배송·상태 관리 |

이현정의 담당 부분은 다음과 같습니다.

- 피드(게시글·첨부파일·댓글) 기능 구현
- 관리자 매출·회원 관리와 권한별 접근 제어
- 주소 검색 API 연동, AWS EC2 배포와 RDS 연동, 배포 스크립트 작성
