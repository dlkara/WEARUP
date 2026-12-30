-- 1단계(계정·권한) DB 변경. 기존 DB에만 실행하고, 새 DB는 wearup_ddl.sql만 사용
-- 순서: 백업 -> [1] 조회 -> 문제 정리 -> [2] -> [3] -> 새 버전 배포 -> [2] 한 번 더 실행
-- [2]를 실행하지 않고 배포하면 기존 소셜 회원은 로그인이 거부됨

-- [1] 조회 ---------------------------------------------------------------

-- 1-1) 중복 아이디. 결과가 있으면 [3]이 실패하므로 먼저 정리
SELECT username, COUNT(*) AS cnt FROM User GROUP BY username HAVING COUNT(*) > 1;
SELECT username, COUNT(*) AS cnt FROM Brand GROUP BY username HAVING COUNT(*) > 1;

-- 1-2) 회원과 브랜드가 함께 쓰는 아이디. 해당 브랜드는 로그인할 수 없음
SELECT u.id AS user_id, b.id AS brand_id, u.username
FROM User u JOIN Brand b ON u.username = b.username;

-- 1-3) 소셜 아이디 형태의 회원. [2]에서 연결할 대상
--      일반 가입으로 미리 만든 계정이 섞일 수 있으니 가입 시각과 연락처를 보고,
--      의심되는 계정은 [2] 실행 전에 아이디를 바꿀 것
SELECT id, username, name, email, phone_num, address, signed_at, status_account
FROM User
WHERE provider IS NULL AND (username LIKE 'kakao\_%' OR username LIKE 'naver\_%')
ORDER BY signed_at;

-- 1-4) 브랜드 가입 오류로 권한이 바뀐 회원. 확인 후 원래 권한으로 복구
--      예: UPDATE User SET auth_id = 1 WHERE id IN (...);
SELECT id, username, auth_id FROM User WHERE auth_id = 2;

-- [2] 기존 소셜 회원 연결 (여러 번 실행해도 안전) -----------------------------
-- 공통 비밀번호로 만든 해시도 로그인에 쓸 수 없는 값으로 바꿈
UPDATE User
SET provider    = LEFT(username, 5),
    provider_id = SUBSTRING(username, 7),
    password    = '!'
WHERE id > 0
  AND provider IS NULL
  AND (username REGEXP '^kakao_[0-9]+$'
    OR username REGEXP '^naver_([0-9]+|[A-Za-z0-9_-]{40,})$');

-- 연결되지 않고 남은 계정 확인
SELECT id, username, signed_at FROM User
WHERE provider IS NULL AND (username LIKE 'kakao\_%' OR username LIKE 'naver\_%');

-- [3] 제약 추가 (한 번만 실행) ----------------------------------------------
ALTER TABLE User MODIFY provider_id VARCHAR(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NULL;
ALTER TABLE User ADD CONSTRAINT UQ_user_username UNIQUE (username);
ALTER TABLE User ADD CONSTRAINT UQ_user_social UNIQUE (provider, provider_id);
ALTER TABLE Brand ADD CONSTRAINT UQ_brand_username UNIQUE (username);
