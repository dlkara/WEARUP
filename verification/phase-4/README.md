# 4단계 — 업무 규칙과 품질

3단계(PR 6) 위에서 작업했다. 결제(H6)와 브랜드 가입 승인은 방향이 정해지지 않아 제외했다.

## 수정 내용

| 문제 | 동작 |
|---|---|
| B1 중복 대여 | 상품 확보, 횟수 차감, 배송지 저장, 대여 등록을 한 트랜잭션으로 처리. 동시에 신청해도 한 명만 성공 |
| B1 대여 중 상품 수정 | 브랜드가 "대여 가능"으로 저장해도 반납 전까지는 대여 불가 유지 |
| B2 구독 기간 | 해지와 재결제 모두 28일 기준. 스케줄러가 멈춰도 만료된 구독으로는 대여할 수 없고, 다음 실행에서 해지 |
| B2 주간 대여 횟수 | 0으로 초기화하는 대신 이번 주 대여 건수로 다시 계산 |
| B2 중복 결제 | 결제 버튼을 여러 번 눌러도 한 번만 기록 |
| H7 글 포인트 | 하루 한 번 500P. 글을 삭제하면 회수하고, 이미 환급해서 모자라면 0까지만 회수 |
| B3 환급 | 은행·예금주·계좌번호를 `RefundRequest`에 저장. 관리자 `환급 관리` 화면에서 지급 완료 또는 반려(포인트 반환) |
| B4 게시글 상세 | 브랜드 계정으로 열어도 오류 없음. 없는 글·상품은 404 |
| B6 목록 조회 | 게시글 15개, 상품 9개씩 조회하고 스크롤하면 다음 페이지를 불러옴. 이미지와 댓글 수는 한 번에 조회 |
| B7 템플릿 캐시 | 운영에서 사용. 개발 중에는 devtools가 자동으로 끔 |
| B8 CI | GitHub Actions에서 전체 테스트 실행, Dependabot 추가. `contextLoads` 수정 |

## 알아둘 점

- 하루 포인트 횟수와 금액은 `PostServiceImpl`의 `REWARD_POINT`와 `write`에서 정한다.
- (5단계에서 환급을 데모로 바꾸면서 계좌 정보는 더 이상 받지 않음) 환급 신청 중인 계좌번호는 DB에 암호화하지 않고 저장한다. 처리가 끝나면 마지막 4자리만 남는다.
- 실제 송금은 관리자가 직접 한 뒤 완료 처리한다.
- 브랜드의 상품 관리 목록은 한 번에 모두 조회한다.
- `ERD/wearup.erd` 그림에는 `RefundRequest`와 `Post.reward_point`가 아직 없다.

## DB 적용

새 DB는 `ERD/wearup_ddl.sql`로 만든다. 데이터를 유지해야 하는 기존 DB만 배포 전에 `ERD/migration/phase4_rules.sql`을 한 번 실행한다.

## 검증 실행

환경 변수와 DB 준비는 `verification/phase-1/README.md`와 같다.

```bash
bash gradlew --init-script verification/phase-a/verification.gradle --init-script verification/phase-1/verification.gradle --init-script verification/phase-2/verification.gradle --init-script verification/phase-3/verification.gradle --init-script verification/phase-4/verification.gradle test
```

결과(MySQL 8.0, JDK 17): 98개 모두 통과. 대여·결제·포인트·환급은 동시 요청으로도 확인했다.

브라우저에서는 상품 목록 스크롤, 환급 신청, 관리자 지급 완료를 확인했다. 마이그레이션은 이전 구조의 빈 DB에 글 1개를 넣고 확인했다.
