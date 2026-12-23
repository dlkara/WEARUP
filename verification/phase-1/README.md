# 1단계 — 계정과 권한 수정

PR 2(`fix/phase-a-authorization`) 위에서 작업했다.

## DB 적용

아직 운영에 배포하지 않았으므로 새 DB는 `ERD/wearup_ddl.sql`로 만들면 되고 아래 절차는 필요 없다. 데이터를 유지해야 하는 기존 DB가 있을 때만 다음 순서를 따른다.

1. DB 백업
2. `ERD/migration/phase1_accounts.sql`의 [1] 조회로 중복 아이디와 의심 계정 정리
3. [2] 기존 소셜 회원 연결, [3] UNIQUE 제약 추가
4. 새 버전 배포
5. 배포 직전에 가입한 소셜 회원을 위해 [2]를 한 번 더 실행

기존 DB에서 [2]를 실행하지 않고 배포하면 기존 소셜 회원의 로그인이 거부된다. `spring.security.user.password`는 더 이상 사용하지 않는다.

## 수정 내용

| 문제 | 동작 |
|---|---|
| C1 회원정보 수정 | 대상은 로그인한 회원으로 고정, 입력은 `UserUpdateForm`으로만 받음 |
| C2 소셜 공통 비밀번호 | 회원별 난수 저장, 소셜 회원의 일반 로그인 차단 |
| C3 브랜드 가입 | `User` 권한을 바꾸던 호출 제거 |
| C8 댓글 | 작성·삭제는 로그인 필요, 작성자는 로그인 정보에서 가져오고 삭제는 본인만 가능 |
| H1 대여 | 본인 상품의 대여만 반납·배송 처리, 본인 상품을 연체 중인 회원만 정지 |
| H2 브랜드 첨부 | 본인 첨부만 업로드·삭제 |
| H8 탈퇴한 소셜 회원 | 로그인 거부, 정지·정지 해제로 되살아나지 않음 |
| H9 소셜 아이디 선점 | `provider + provider_id`로 식별, 소셜 접두사 가입 금지, 가입 폼의 소셜 필드 무시 |
| H10 아이디 충돌 | 회원·브랜드 교차 검사, UNIQUE 제약 추가 |

회원과 브랜드 테이블 사이에는 DB 제약이 없으므로, 같은 아이디로 회원과 브랜드가 동시에 가입하는 경우는 막지 못한다.

## 검증 실행

`AccountDatabaseTest`는 모든 테이블을 지우고 다시 만든다. 로컬의 `wearup_verify` DB에서만 실행되며, 환경 변수가 없으면 건너뛴다.

```bash
export WEARUP_VERIFY_DB_URL='jdbc:mysql://127.0.0.1:3306/wearup_verify?serverTimezone=Asia/Seoul&characterEncoding=UTF-8'
export WEARUP_VERIFY_DB_USER=root
export WEARUP_VERIFY_DB_PASSWORD=...
bash gradlew --init-script verification/phase-a/verification.gradle --init-script verification/phase-1/verification.gradle test
```

결과(MySQL 8.0, JDK 17): 44개 중 43개 통과. 실패 1개는 기존 `WearupApplicationTests.contextLoads`로, 테스트에 OAuth 등록 정보가 비어 있어 실패한다. 실제 카카오·네이버 서버를 거치는 로그인은 확인하지 않았다.
