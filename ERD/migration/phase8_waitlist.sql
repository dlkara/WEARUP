-- 기존 데이터를 유지하는 DB에만 실행 (새 DB는 wearup_ddl.sql에 포함됨)
-- 새 버전을 배포하기 전에 한 번 실행 (대기 테이블이 있어야 새 버전의 대기 기능이 동작)
-- 배포가 끝난 직후 한 번 더 실행해도 됨 (이미 있으면 건너뜀)
-- 여러 번 실행해도 결과가 같도록 작성
SET NAMES utf8mb4;
SET time_zone = '+09:00';

-- [1] 상품 예약 대기 순서. 차례가 오면 같은 상품·같은 날짜의 예약(Reservation)과 연결됨
CREATE TABLE IF NOT EXISTS Waitlist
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
