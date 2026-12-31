# 6단계 검증: 사용성과 운영 개선

환경 변수와 DB 준비는 `verification/phase-1/README.md`와 같다.

```bash
args=(); for file in verification/*/verification.gradle; do args+=(--init-script "$file"); done
bash gradlew "${args[@]}" test
```

## 확인하는 내용

- **연체·로그인 안내(`StatusAndLoginTest`)**: 브랜드가 목록을 열지 않아도 매시 연체로 바뀌고, 탈퇴·승인 상태는 비밀번호가 맞을 때만 안내한다. 소셜 회원의 아이디로 로그인하면 없는 아이디와 같은 안내가 나온다.
- **검색(`SearchTest`)**: 상품은 상품명·브랜드명, 게시글은 본문·상품명으로 찾는다. 카테고리와 함께 쓸 수 있고, 다음 페이지에서도 검색어가 유지된다. `%` 같은 문자도 그대로 찾는다.
