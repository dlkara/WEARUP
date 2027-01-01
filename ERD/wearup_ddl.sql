-- 접속 도구의 기본 문자셋과 관계없이 한글 주석을 그대로 저장
SET NAMES utf8mb4;
SET SESSION FOREIGN_KEY_CHECKS = 0;
DROP TABLE IF EXISTS Attachment;
DROP TABLE IF EXISTS BrandAttachment;
DROP TABLE IF EXISTS ItemAttachment;
DROP TABLE IF EXISTS Authority;
DROP TABLE IF EXISTS Brand;
DROP TABLE IF EXISTS Comment;
DROP TABLE IF EXISTS Item;
DROP TABLE IF EXISTS Notification;
DROP TABLE IF EXISTS PasswordReset;
DROP TABLE IF EXISTS Payment;
DROP TABLE IF EXISTS Plan;
DROP TABLE IF EXISTS Post;
DROP TABLE IF EXISTS RefundRequest;
DROP TABLE IF EXISTS Rental;
DROP TABLE IF EXISTS Reservation;
DROP TABLE IF EXISTS User;
DROP TABLE IF EXISTS Waitlist;


CREATE TABLE Attachment
(
    id         INT          NOT NULL AUTO_INCREMENT,
    post_id    INT          NOT NULL,
    sourcename VARCHAR(100) NULL,
    filename   VARCHAR(100) NOT NULL,
    PRIMARY KEY (id)
);

CREATE TABLE BrandAttachment
(
    id         INT          NOT NULL AUTO_INCREMENT,
    brand_id    INT         NOT NULL,
    sourcename VARCHAR(100) NULL,
    filename   VARCHAR(100) NULL,
    PRIMARY KEY (id)
);

CREATE TABLE ItemAttachment
(
    id         INT          NOT NULL AUTO_INCREMENT,
    item_id    INT          NOT NULL,
    sourcename VARCHAR(100) NOT NULL,
    filename   VARCHAR(100) NOT NULL,
    PRIMARY KEY (id)
);


CREATE TABLE Authority
(
    id    INT                             NOT NULL AUTO_INCREMENT,
    grade ENUM ('USER', 'BRAND', 'ADMIN') NOT NULL,
    PRIMARY KEY (id)
);


CREATE TABLE Brand
(
    id              INT           NOT NULL AUTO_INCREMENT,
    auth_id         INT           NOT NULL,
    name            VARCHAR(100)  NOT NULL,
    username        VARCHAR(100)  NOT NULL,
    password        VARCHAR(100)  NOT NULL,
    phone_num       VARCHAR(13)   NOT NULL,
    email           VARCHAR(100)  NULL COMMENT '비밀번호 찾기에 사용',
    description     VARCHAR(1000) NULL,
    is_actived      BOOLEAN       NOT NULL DEFAULT TRUE,
    approval        ENUM ('PENDING', 'APPROVED', 'REJECTED') NOT NULL DEFAULT 'PENDING' COMMENT '가입 승인. 승인 전에는 로그인 불가',
    PRIMARY KEY (id)
);

CREATE TABLE Comment
(
    id      INT          NOT NULL AUTO_INCREMENT,
    user_id INT          NOT NULL,
    post_id INT          NOT NULL,
    content VARCHAR(200) NOT NULL,
    regdate DATETIME     NOT NULL DEFAULT now(),
    PRIMARY KEY (id)
);

CREATE TABLE Item
(
    id               INT                  NOT NULL AUTO_INCREMENT,
    brand_id         INT                  NOT NULL,
    name             VARCHAR(100)         NOT NULL,
    category         VARCHAR(20)          NOT NULL,
    description      VARCHAR(1000)        NULL,
    is_available     BOOLEAN              NOT NULL DEFAULT true,
    is_paused        BOOLEAN              NOT NULL DEFAULT false COMMENT '브랜드가 대여를 중지한 상태',
    item_status      ENUM ('A', 'B', 'C') NOT NULL,
    is_exist         BOOLEAN              NOT NULL DEFAULT true,
    created_at       DATETIME             NOT NULL DEFAULT now(),
    PRIMARY KEY (id)
);


CREATE TABLE Payment
(
    id      INT      NOT NULL AUTO_INCREMENT,
    user_id INT      NOT NULL,
    plan_id INT      NOT NULL,
    price   INT      NOT NULL,
    paid_at DATETIME NOT NULL DEFAULT now(),
    PRIMARY KEY (id)
) COMMENT '결제 히스토리';

CREATE TABLE Plan
(
    id    INT                            NOT NULL AUTO_INCREMENT,
    type  ENUM ('SILVER', 'GOLD', 'VIP') NOT NULL,
    price INT                            NOT NULL COMMENT '구독 비용',
    count INT                            NOT NULL COMMENT '대여 가능 총 횟수',
    PRIMARY KEY (id)
);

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

CREATE TABLE Post
(
    id         INT           NOT NULL AUTO_INCREMENT,
    user_id    INT           NOT NULL,
    content    VARCHAR(1000) NOT NULL,
    items      VARCHAR(1000) NOT NULL,
    created_at DATETIME      NOT NULL DEFAULT now(),
    reward_point INT         NOT NULL DEFAULT 0 COMMENT '이 글로 지급한 포인트. 삭제하면 회수',
    PRIMARY KEY (id)
);

CREATE TABLE RefundRequest
(
    id             INT                                        NOT NULL AUTO_INCREMENT,
    user_id        INT                                        NOT NULL,
    amount         INT                                        NOT NULL,
    status         ENUM ('REQUESTED', 'COMPLETED', 'REJECTED') NOT NULL DEFAULT 'REQUESTED',
    requested_at   DATETIME                                   NOT NULL DEFAULT now(),
    processed_at   DATETIME                                   NULL,
    PRIMARY KEY (id)
) COMMENT '포인트 환급 신청 (데모, 실제 지급 없음)';

CREATE TABLE Rental
(
    id            INT                                    NOT NULL AUTO_INCREMENT,
    user_id       INT                                    NOT NULL,
    item_id       INT                                    NOT NULL,
    rented_at     DATETIME                               NOT NULL DEFAULT now(),
    return_due_at DATETIME                               NOT NULL,
    returned_at   DATETIME                               NULL,
    status        VARCHAR(50)                            NOT NULL DEFAULT 'RENTED',
    delivered     BOOLEAN                                NOT NULL DEFAULT false,
    PRIMARY KEY (id)
);

CREATE TABLE Reservation
(
    id            INT                                                                 NOT NULL AUTO_INCREMENT,
    user_id       INT                                                                 NOT NULL,
    item_id       INT                                                                 NOT NULL,
    rental_id     INT                                                                 NULL,
    start_date    DATE                                                                NOT NULL,
    end_date      DATE                                                                NOT NULL COMMENT '반납 예정일',
    blocked_until DATE                                                                NOT NULL COMMENT '정비 기간을 포함해 막히는 마지막 날',
    status        ENUM ('HELD', 'CONFIRMED', 'IN_USE', 'DONE', 'CANCELLED', 'EXPIRED') NOT NULL,
    hold_expires_at DATETIME                                                          NULL,
    cancel_reason VARCHAR(50)                                                         NULL,
    created_at    DATETIME                                                            NOT NULL DEFAULT now(),
    PRIMARY KEY (id),
    UNIQUE KEY UK_Reservation_rental (rental_id),
    KEY IX_Reservation_item (item_id, start_date),
    KEY IX_Reservation_user (user_id, start_date),
    CONSTRAINT FK_User_TO_Reservation FOREIGN KEY (user_id) REFERENCES User (id) ON DELETE CASCADE,
    CONSTRAINT FK_Item_TO_Reservation FOREIGN KEY (item_id) REFERENCES Item (id) ON DELETE CASCADE,
    CONSTRAINT FK_Rental_TO_Reservation FOREIGN KEY (rental_id) REFERENCES Rental (id) ON DELETE CASCADE
) COMMENT '상품 예약과 대여 기간 (정비 기간 포함)';

CREATE TABLE User
(
    id             INT                                    NOT NULL AUTO_INCREMENT,
    auth_id        INT                                    NOT NULL,
    plan_id        INT                                    NULL,
    username       VARCHAR(100)                           NOT NULL,
    password       VARCHAR(100)                           NOT NULL,
    name           VARCHAR(30)                            NOT NULL,
    phone_num      VARCHAR(15)                            NULL,
    email          VARCHAR(100)                           NULL,
    point          INT                                    NOT NULL DEFAULT 0,
    zipcode        VARCHAR(100)                           NULL,
    address        VARCHAR(100)                           NULL,
    address_detail VARCHAR(100)                           NULL,
    provider       VARCHAR(100)                           NULL,
    provider_id    VARCHAR(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NULL,
    signed_at      DATETIME                               NOT NULL DEFAULT now(),
    paid_at        DATETIME                               NULL,
    status_plan    ENUM ('ACTIVE', 'INACTIVE')            NOT NULL DEFAULT 'INACTIVE',
    status_account VARCHAR(50)                            NOT NULL DEFAULT 'ACTIVE' COMMENT '계정 상태',
    rental_cnt     INT                                    NOT NULL DEFAULT 0 COMMENT '이번주에 대여한 횟수',
    PRIMARY KEY (id)
);

CREATE TABLE Waitlist
(
    id             INT                                                                  NOT NULL AUTO_INCREMENT,
    user_id        INT                                                                  NOT NULL,
    item_id        INT                                                                  NOT NULL,
    start_date     DATE                                                                 NOT NULL,
    status         ENUM ('WAITING', 'OFFERED', 'ACCEPTED', 'EXPIRED', 'CANCELLED')      NOT NULL,
    reservation_id INT                                                                  NULL,
    created_at     DATETIME                                                             NOT NULL DEFAULT now(),
    PRIMARY KEY (id),
    UNIQUE KEY UK_Waitlist_reservation (reservation_id),
    KEY IX_Waitlist_item (item_id, status, id),
    KEY IX_Waitlist_user (user_id, status),
    CONSTRAINT FK_User_TO_Waitlist FOREIGN KEY (user_id) REFERENCES User (id) ON DELETE CASCADE,
    CONSTRAINT FK_Item_TO_Waitlist FOREIGN KEY (item_id) REFERENCES Item (id) ON DELETE CASCADE,
    CONSTRAINT FK_Reservation_TO_Waitlist FOREIGN KEY (reservation_id) REFERENCES Reservation (id) ON DELETE CASCADE
) COMMENT '상품 예약 대기 순서';

ALTER TABLE Attachment
    ADD CONSTRAINT FK_Post_TO_Attachment
        FOREIGN KEY (post_id)
            REFERENCES Post (id)
            ON DELETE CASCADE
;

ALTER TABLE BrandAttachment
    ADD CONSTRAINT FK_Post_TO_BrandAttachment
        FOREIGN KEY (brand_id)
            REFERENCES Brand (id)
            ON DELETE CASCADE
;

ALTER TABLE ItemAttachment
    ADD CONSTRAINT FK_Post_TO_ItemAttachment
        FOREIGN KEY (item_id)
            REFERENCES Item (id)
            ON DELETE CASCADE
;

ALTER TABLE Brand
    ADD CONSTRAINT UQ_brand UNIQUE (name);

ALTER TABLE Brand
    ADD CONSTRAINT UQ_brand_username UNIQUE (username);

ALTER TABLE User
    ADD CONSTRAINT UQ_user_username UNIQUE (username);

ALTER TABLE User
    ADD CONSTRAINT UQ_user_social UNIQUE (provider, provider_id);

ALTER TABLE Brand
    ADD CONSTRAINT FK_Brand_TO_Authority
        FOREIGN KEY (auth_id)
            REFERENCES Authority (id)
            ON DELETE CASCADE
;

ALTER TABLE Comment
    ADD CONSTRAINT FK_User_TO_Comment
        FOREIGN KEY (user_id)
            REFERENCES User (id)
            ON DELETE CASCADE
;

ALTER TABLE Comment
    ADD CONSTRAINT FK_Post_TO_Comment
        FOREIGN KEY (post_id)
            REFERENCES Post (id)
            ON DELETE CASCADE
;

ALTER TABLE Item
    ADD CONSTRAINT FK_Brand_TO_Item
        FOREIGN KEY (brand_id)
            REFERENCES Brand (id)
            ON DELETE CASCADE
;

ALTER TABLE Payment
    ADD CONSTRAINT FK_User_TO_Payment
        FOREIGN KEY (user_id)
            REFERENCES User (id)
            ON DELETE CASCADE
;

ALTER TABLE Payment
    ADD CONSTRAINT FK_Plan_TO_Payment
        FOREIGN KEY (plan_id)
            REFERENCES Plan (id)
            ON DELETE CASCADE
;

ALTER TABLE Post
    ADD CONSTRAINT FK_User_TO_Post
        FOREIGN KEY (user_id)
            REFERENCES User (id)
            ON DELETE CASCADE
;

ALTER TABLE RefundRequest
    ADD CONSTRAINT FK_User_TO_RefundRequest
        FOREIGN KEY (user_id)
            REFERENCES User (id)
            ON DELETE CASCADE
;

ALTER TABLE Rental
    ADD CONSTRAINT FK_User_TO_Rental
        FOREIGN KEY (user_id)
            REFERENCES User (id)
            ON DELETE CASCADE
;

ALTER TABLE Rental
    ADD CONSTRAINT FK_Item_TO_Rental
        FOREIGN KEY (item_id)
            REFERENCES Item (id)
            ON DELETE CASCADE
;

ALTER TABLE User
    ADD CONSTRAINT FK_Authority_TO_User
        FOREIGN KEY (auth_id)
            REFERENCES Authority (id)
            ON DELETE CASCADE
;

ALTER TABLE User
    ADD CONSTRAINT FK_Plan_TO_User
        FOREIGN KEY (plan_id)
            REFERENCES Plan (id)
            ON DELETE CASCADE
;