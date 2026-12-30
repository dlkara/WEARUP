# 6단계 검증: 사용성과 운영 개선

환경 변수와 DB 준비는 `verification/phase-1/README.md`와 같다.

```bash
args=(); for file in verification/*/verification.gradle; do args+=(--init-script "$file"); done
bash gradlew "${args[@]}" test
```

## 확인하는 내용

- **연체·로그인 안내(`StatusAndLoginTest`)**: 브랜드가 목록을 열지 않아도 매시 연체로 바뀌고, 탈퇴·승인 상태는 비밀번호가 맞을 때만 안내한다. 소셜 회원의 아이디로 로그인하면 없는 아이디와 같은 안내가 나온다.
