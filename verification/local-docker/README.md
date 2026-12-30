# 로컬 Docker 구성 검증

## 자동 테스트

다른 단계와 함께 실행한다. 환경 변수와 DB 준비는 `verification/phase-1/README.md`와 같고, GitHub Actions에서도 같은 테스트를 실행한다.

```bash
args=(); for file in verification/*/verification.gradle; do args+=(--init-script "$file"); done
bash gradlew "${args[@]}" test
```

결과(MySQL 8.0, JDK 17): 107개 모두 통과. 이 중 3개가 로컬 프로필 검사로, OAuth 키 없이 시작되는지, 소셜 로그인 버튼이 숨겨지는지, 업로드 폴더가 만들어지고 조회되는지 확인한다.

## 컨테이너에서 확인한 동작

Docker Engine 29.10, MySQL 8.4에서 `docs/local-docker.md`의 순서대로 실행했다.

| 동작 | 결과 |
|---|---|
| 이미지 빌드, 앱·DB 시작 | 둘 다 healthy, 앱은 일반 사용자(UID 10001)로 실행 |
| 새 DB 초기화 | 스키마와 권한·요금제 기준 데이터 생성 |
| 회원·브랜드 가입, 관리자 전환, 브랜드 승인 | 승인 전 로그인 거부, 승인 후 로그인 |
| 게시글·상품·로고 이미지 등록 | 저장하고 화면에서 조회 |
| `down` 후 `up` | DB와 업로드 파일 유지 |

## 확인하지 않은 범위

- 게시글·상품의 수정과 삭제는 컨테이너에서 따로 확인하지 않았다. 같은 코드를 자동 테스트로 확인한다.
- IDE에서 앱을 실행하고 DB만 Docker로 띄우는 방식은 확인하지 않았다.
