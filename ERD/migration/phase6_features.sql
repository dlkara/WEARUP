-- 기존 데이터를 유지하는 DB에만 실행 (새 DB는 wearup_ddl.sql에 포함됨)
-- 새 버전을 배포하기 전에 한 번 실행
SET NAMES utf8mb4;

-- [1] 알림
CREATE TABLE Notification
(
    id         INT          NOT NULL AUTO_INCREMENT,
    user_id    INT          NULL COMMENT '받는 회원. 브랜드가 받으면 NULL',
    brand_id   INT          NULL COMMENT '받는 브랜드. 회원이 받으면 NULL',
    message    VARCHAR(300) NOT NULL,
    link       VARCHAR(100) NOT NULL COMMENT '눌렀을 때 이동할 화면',
    dedupe_key VARCHAR(50)  NULL COMMENT '같은 일로 두 번 알리지 않기 위한 값',
    created_at DATETIME     NOT NULL DEFAULT now(),
    read_at    DATETIME     NULL,
    PRIMARY KEY (id),
    UNIQUE KEY UK_Notification_dedupe (dedupe_key),
    CONSTRAINT FK_User_TO_Notification FOREIGN KEY (user_id) REFERENCES User (id) ON DELETE CASCADE,
    CONSTRAINT FK_Brand_TO_Notification FOREIGN KEY (brand_id) REFERENCES Brand (id) ON DELETE CASCADE
) COMMENT '회원과 브랜드에게 보여줄 알림';

-- [2] 비밀번호 찾기
ALTER TABLE Brand
    ADD COLUMN email VARCHAR(100) NULL COMMENT '비밀번호 찾기에 사용' AFTER phone_num;

CREATE TABLE PasswordReset
(
    id         INT      NOT NULL AUTO_INCREMENT,
    user_id    INT      NULL,
    brand_id   INT      NULL,
    token_hash CHAR(64) NOT NULL COMMENT '메일로 보낸 값의 SHA-256. 원래 값은 저장하지 않음',
    created_at DATETIME NOT NULL DEFAULT now(),
    PRIMARY KEY (id),
    UNIQUE KEY UK_PasswordReset_token (token_hash),
    CONSTRAINT FK_User_TO_PasswordReset FOREIGN KEY (user_id) REFERENCES User (id) ON DELETE CASCADE,
    CONSTRAINT FK_Brand_TO_PasswordReset FOREIGN KEY (brand_id) REFERENCES Brand (id) ON DELETE CASCADE
) COMMENT '비밀번호 재설정 요청';
