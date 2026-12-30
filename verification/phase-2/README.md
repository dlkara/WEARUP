# 2단계 — 업로드와 XSS 수정

1단계(PR 4) 위에서 작업했다.

## 수정 내용

| 문제 | 동작 |
|---|---|
| C4 경로 탈출 | 저장명을 서버가 만든 UUID와 판단한 형식의 확장자로만 구성 |
| C5 형식 검사 없음 | `FileStorageService`가 실제 내용으로 JPG·PNG·GIF·BMP·WEBP만 허용. 게시글·상품·브랜드 업로드와 삭제가 모두 이 경로 사용 |
| C5 남아 있는 파일 | `/upload/**` 응답에 스크립트 실행을 막는 CSP 추가 |
| C6 본문 | `HtmlSanitizer`로 저장·조회 시 정화. 에디터의 글자 서식은 유지 |
| C6 댓글·관리자 화면 | JS에서 `text()`로만 출력 |
| 글쓰기 화면 | 검증 실패 후 입력을 다시 보여줄 때 `th:utext` 대신 `th:text` 사용 |
| H5 업로드 한도 | 파일 5MB, 요청 20MB. 넘으면 413과 안내 문구 |

## 알아둘 점

- 본문에 넣은 동영상(iframe)과 붙여넣은 이미지(data URI)는 제거된다.
- WEBP는 JDK에 디코더가 없어 파일 구조만 확인한다.
- CMYK JPEG처럼 JDK가 읽지 못하는 이미지는 거부된다.
- 이미지의 촬영 위치 같은 메타데이터는 지우지 않는다.
- 브랜드 가입 로고는 여전히 비로그인으로 올릴 수 있다. 형식과 크기만 제한되며 횟수 제한은 3단계 작업이다.

## 검증 실행

환경 변수와 DB 준비는 `verification/phase-1/README.md`와 같다.

```bash
bash gradlew --init-script verification/phase-a/verification.gradle --init-script verification/phase-1/verification.gradle --init-script verification/phase-2/verification.gradle test
```

결과(MySQL 8.0, JDK 17): 71개 중 70개 통과. 실패 1개는 기존 `WearupApplicationTests.contextLoads`다.

댓글과 관리자 회원 화면은 JS로 그려지므로, 악성 아이디·이름·상품명·댓글·본문을 넣은 앱을 로컬에 띄워 브라우저로 확인했다. 모두 글자로만 표시됐고 댓글 작성·삭제도 정상 동작했다.
