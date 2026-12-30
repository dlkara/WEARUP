-- 기존 데이터를 유지하는 DB에만 실행 (새 DB는 wearup_ddl.sql에 포함됨)
-- 새 버전을 배포하기 전에 한 번 실행

-- [1] 글마다 지급한 포인트 기록. 이전 글은 모두 500P를 받았음
ALTER TABLE Post
    ADD COLUMN reward_point INT NOT NULL DEFAULT 0 COMMENT '이 글로 지급한 포인트. 삭제하면 회수';
UPDATE Post SET reward_point = 500;

-- [2] 환급 신청 테이블
CREATE TABLE RefundRequest
(
    id             INT                                        NOT NULL AUTO_INCREMENT,
    user_id        INT                                        NOT NULL,
    amount         INT                                        NOT NULL,
    bank_name      VARCHAR(30)                                NOT NULL,
    holder         VARCHAR(30)                                NOT NULL,
    account_number VARCHAR(30)                                NOT NULL COMMENT '처리가 끝나면 마지막 4자리만 남김',
    status         ENUM ('REQUESTED', 'COMPLETED', 'REJECTED') NOT NULL DEFAULT 'REQUESTED',
    requested_at   DATETIME                                   NOT NULL DEFAULT now(),
    processed_at   DATETIME                                   NULL,
    PRIMARY KEY (id),
    CONSTRAINT FK_User_TO_RefundRequest FOREIGN KEY (user_id) REFERENCES User (id) ON DELETE CASCADE
) COMMENT '포인트 환급 신청';

-- [3] 여러 명이 동시에 대여 중인 상품 확인. 결과가 있으면 브랜드와 직접 정리
SELECT item_id, COUNT(*) AS renting
FROM Rental
WHERE returned_at IS NULL
GROUP BY item_id
HAVING COUNT(*) > 1;
