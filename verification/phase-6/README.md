# 6단계 검증: 사용성과 운영 개선

환경 변수와 DB 준비는 `verification/phase-1/README.md`와 같다.

```bash
args=(); for file in verification/*/verification.gradle; do args+=(--init-script "$file"); done
bash gradlew "${args[@]}" test
```

## 확인하는 내용

- **연체·로그인 안내(`StatusAndLoginTest`)**: 브랜드가 목록을 열지 않아도 매시 연체로 바뀌고, 탈퇴·승인 상태는 비밀번호가 맞을 때만 안내한다. 소셜 회원의 아이디로 로그인하면 없는 아이디와 같은 안내가 나온다.
- **검색(`SearchTest`)**: 상품은 상품명·브랜드명, 게시글은 본문·상품명으로 찾는다. 카테고리와 함께 쓸 수 있고, 다음 페이지에서도 검색어가 유지된다. `%` 같은 문자도 그대로 찾는다.
- **알림(`NotificationTest`)**: 브랜드 승인, 새 주문, 배송 완료, 반납 하루 전, 연체, 정지와 해제, 환급 결과를 받는 사람에게만 한 번씩 보여준다.
- **비밀번호 찾기(`PasswordResetTest`)**: 아이디와 이메일이 모두 맞을 때만 메일을 보내고 화면 안내는 항상 같다. 링크는 30분 동안 한 번만 쓸 수 있고, 바꾸면 모든 기기에서 로그아웃된다. 이메일을 바꾸려면 현재 비밀번호가 필요하다.
