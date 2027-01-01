-- 부하 테스트 초기 데이터 (wearup_load 전용)
-- run.sh가 @load_hash(비밀번호 해시)와 @paid_day(결제일, 한국 날짜)를 넘겨 줌
SET NAMES utf8mb4;

INSERT INTO Authority(grade)
VALUES ('USER'),
       ('BRAND'),
       ('ADMIN');

INSERT INTO Plan(type, price, count)
VALUES ('SILVER', 50000, 3),
       ('GOLD', 70000, 5),
       ('VIP', 100000, 10);

-- 승인된 브랜드 1개
INSERT INTO Brand (auth_id, name, username, password, phone_num, is_actived, approval, description)
VALUES (2, '부하테스트 브랜드', 'loadbrand', @load_hash, '02-0000-0000', TRUE, 'APPROVED', '부하 테스트용 브랜드');

-- 상품 10개 (모두 대여 가능, 중지 아님)
INSERT INTO Item (brand_id, name, category, is_available, is_paused, item_status, is_exist, description)
WITH RECURSIVE seq AS (
    SELECT 1 AS n
    UNION ALL
    SELECT n + 1 FROM seq WHERE n < 10
)
SELECT 1, CONCAT('부하 상품 ', LPAD(n, 2, '0')), '아우터', TRUE, FALSE, 'A', TRUE, '부하 테스트용 상품'
FROM seq;

-- 회원 102명: load001~load100은 동시 예약 대상, load101은 시나리오 3의 주인, load102는 시나리오 3의 대기자
-- 모두 VIP 구독 중이고 결제일은 오늘
INSERT INTO User (auth_id, plan_id, username, password, name, phone_num, zipcode, address, address_detail,
                  point, status_plan, status_account, paid_at, rental_cnt)
WITH RECURSIVE seq AS (
    SELECT 1 AS n
    UNION ALL
    SELECT n + 1 FROM seq WHERE n < 102
)
SELECT 1,
       (SELECT id FROM Plan WHERE type = 'VIP'),
       CONCAT('load', LPAD(n, 3, '0')),
       @load_hash,
       CONCAT('부하회원', LPAD(n, 3, '0')),
       CONCAT('010-7000-', LPAD(n, 4, '0')),
       '63534',
       '제주특별자치도 서귀포시 가가로 14',
       '101호',
       0,
       'ACTIVE',
       'ACTIVE',
       CONCAT(@paid_day, ' 00:00:00'),
       0
FROM seq;
