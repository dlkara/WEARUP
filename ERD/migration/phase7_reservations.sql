-- 기존 데이터를 유지하는 DB에만 실행 (새 DB는 wearup_ddl.sql에 포함됨)
-- 새 버전을 배포하기 전에 한 번, 배포가 끝난 직후 한 번 더 실행 (그 사이 반납은 구버전이 처리)
-- 배포에 실패해 구버전을 사용했다면, 새 버전을 다시 배포하기 전에 한 번 더 실행
-- 구버전에서 중지 상품을 대여 가능으로 바꿨다면 다시 중지 상태가 되므로 브랜드가 다시 대여 가능으로 바꿔야 함
-- 시각은 한국 시간 기준. DB 서버가 UTC로 저장했다면 기존 시각을 먼저 변환
-- 여러 번 실행해도 결과가 같도록 작성
SET NAMES utf8mb4;
SET time_zone = '+09:00';

-- [1] 브랜드 대여 중지 상태. MySQL은 ADD COLUMN IF NOT EXISTS가 없어 정보 스키마로 확인
SET @has_is_paused := (
    SELECT COUNT(*) FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'Item' AND COLUMN_NAME = 'is_paused'
);
SET @sql_is_paused := IF(@has_is_paused = 0,
    'ALTER TABLE Item ADD COLUMN is_paused BOOLEAN NOT NULL DEFAULT false COMMENT ''브랜드가 대여를 중지한 상태'' AFTER is_available',
    'SELECT 1');
PREPARE stmt_is_paused FROM @sql_is_paused;
EXECUTE stmt_is_paused;
DEALLOCATE PREPARE stmt_is_paused;

-- [2] 예약 테이블
CREATE TABLE IF NOT EXISTS Reservation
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

-- [3] 이미 반납된 대여는 예약을 끝내고, 반납일 다음 날부터 2일 정비 기간을 막음
UPDATE Reservation r
    JOIN Rental ra ON r.rental_id = ra.id
SET r.status = 'DONE',
    r.blocked_until = DATE_ADD(DATE(ra.returned_at), INTERVAL 2 DAY)
WHERE r.status = 'IN_USE'
  AND ra.returned_at IS NOT NULL;

-- [4] 아직 반납 전인 대여마다 사용 중 예약을 하나씩 만듦 (이미 있으면 건너뜀)
-- - 반납 예정일이 지났으면 오늘부터 정비 기간을 계산
INSERT INTO Reservation (user_id, item_id, rental_id, start_date, end_date, blocked_until, status, created_at)
SELECT ra.user_id,
       ra.item_id,
       ra.id,
       DATE(ra.rented_at),
       DATE(ra.return_due_at),
       DATE_ADD(GREATEST(DATE(ra.return_due_at), CURDATE()), INTERVAL 2 DAY),
       'IN_USE',
       ra.rented_at
FROM Rental ra
WHERE ra.returned_at IS NULL
  AND NOT EXISTS (SELECT 1 FROM Reservation r WHERE r.rental_id = ra.id);

-- [5] 대여 중인데 대여 가능으로 남은 상품을 맞춤
UPDATE Item i
SET i.is_available = false
WHERE i.is_available = true
  AND EXISTS (SELECT 1 FROM Rental r WHERE r.item_id = i.id AND r.returned_at IS NULL);

-- [6] 브랜드가 중지해 둔 상품(대여 중이 아니고 대여 불가)은 중지 상태로 표시
UPDATE Item i
SET i.is_paused = true
WHERE i.is_paused = false
  AND i.is_available = false
  AND NOT EXISTS (SELECT 1 FROM Rental r WHERE r.item_id = i.id AND r.returned_at IS NULL);

-- [7] 중지 상태인 상품은 대여 불가로 맞춤
UPDATE Item
SET is_available = false
WHERE is_paused = true
  AND is_available = true;
