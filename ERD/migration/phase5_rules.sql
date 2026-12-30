-- 기존 데이터를 유지하는 DB에만 실행 (새 DB는 wearup_ddl.sql에 포함됨)
-- 새 버전을 배포하기 전에 한 번 실행

-- [1] 브랜드 가입 승인
ALTER TABLE Brand
    ADD COLUMN approval ENUM ('PENDING', 'APPROVED', 'REJECTED') NOT NULL DEFAULT 'PENDING' COMMENT '가입 승인. 승인 전에는 로그인 불가';
-- 이미 활동 중인 브랜드는 승인된 것으로 처리
UPDATE Brand SET approval = 'APPROVED';

-- [2] 환급은 데모이므로 저장해 둔 계좌 정보를 삭제 (되돌릴 수 없음)
ALTER TABLE RefundRequest
    DROP COLUMN bank_name,
    DROP COLUMN holder,
    DROP COLUMN account_number;
