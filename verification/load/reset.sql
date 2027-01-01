-- 라운드마다 예약 상태를 초기화 (wearup_load 전용)
-- run.sh가 @scenario(1~3)와 @start_date(오늘 + 5일)를 넘겨 줌

-- 대기와 예약을 모두 비움. Waitlist는 Reservation을 참조하므로 함께 정리됨
DELETE FROM Waitlist;
DELETE FROM Reservation;

-- 시나리오 3 준비: 주인(load101)이 1번 상품을 그 날짜에 예약해 둠 (CONFIRMED)
INSERT INTO Reservation (user_id, item_id, start_date, end_date, blocked_until, status, created_at)
SELECT u.id, 1, @start_date,
       DATE_ADD(@start_date, INTERVAL 7 DAY),
       DATE_ADD(@start_date, INTERVAL 9 DAY),
       'CONFIRMED', NOW()
FROM User u
WHERE @scenario = 3 AND u.username = 'load101';

-- 시나리오 3 준비: 대기자(load102)가 같은 상품·날짜에 WAITING으로 줄을 섬
INSERT INTO Waitlist (user_id, item_id, start_date, status, created_at)
SELECT u.id, 1, @start_date, 'WAITING', NOW()
FROM User u
WHERE @scenario = 3 AND u.username = 'load102';
