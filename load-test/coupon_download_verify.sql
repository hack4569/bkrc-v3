USE book_recommend;

-- coupon_download_5000rps_test.js 실행 후 DB 정합성을 확인합니다.
-- 발급 구조: Redis Lua 재고 차감 → Kafka(issuance.requested) 발행 → IssuanceWorker가 issuance 테이블에 저장.
-- 주의: DB 저장은 비동기이므로 반드시 Kafka consumer lag가 0이 된 뒤 실행해야 합니다. 그 전에는 건수가 모자라게 나옵니다.
--   docker compose exec kafka /opt/kafka/bin/kafka-consumer-groups.sh \
--     --bootstrap-server localhost:9092 --describe --group issuance-worker

-- 부하테스트에 사용한 쿠폰 ID로 변경하세요.
SET @coupon_id = 1;
-- k6 스크립트의 MEMBER_ID_BASE(900000000000000000) + 1 ~ 전체 요청 수(기본 5,000 × 30초 = 150,000) 범위입니다.
SET @first_member_id = 900000000000000001;
SET @last_member_id  = 900000000000150000;
-- k6 EXPECTED_SUCCESS_COUNT(= 테스트 전 Redis 재고)와 같아야 합니다.
SET @expected_count  = 100000;

-- 1. 쿠폰 총 수량 대비 실제 issuance 저장 건수를 비교합니다(초과 발급 확인).
-- 주의: Redis 재고를 total_quantity와 다르게 넣었다면 stock_not_exceeded는 참고용으로만 보세요.
SELECT
    c.coupon_id,
    c.total_quantity,
    c.issued_quantity,
    COUNT(i.id)                     AS actual_issued_count,
    COUNT(i.id) <= c.total_quantity AS stock_not_exceeded
FROM coupon c
LEFT JOIN issuance i ON i.coupon_id = c.coupon_id
WHERE c.coupon_id = @coupon_id
GROUP BY c.coupon_id, c.total_quantity, c.issued_quantity;

-- 2. 이번 부하테스트 회원에게 저장된 건수가 기대값(k6 성공 응답 수)과 같은지 확인합니다.
-- 모자라면 Kafka 미소비(lag), DLT 적재, 또는 발행 유실(Redis 차감 후 publish 실패)을 의심합니다.
SELECT
    COUNT(*)                  AS issued_to_load_test_members,
    COUNT(DISTINCT member_id) AS distinct_issued_members,
    COUNT(*) = @expected_count AS expected_count_matches
FROM issuance
WHERE coupon_id = @coupon_id
  AND member_id BETWEEN @first_member_id AND @last_member_id;

-- 3. 동일 쿠폰이 같은 회원에게 두 번 이상 저장됐는지 확인합니다.
-- uk_issuance_member_coupon 유니크 제약이 있으므로 정상이라면 항상 0행입니다.
SELECT
    coupon_id,
    member_id,
    COUNT(*) AS duplicate_count
FROM issuance
WHERE coupon_id = @coupon_id
GROUP BY coupon_id, member_id
HAVING COUNT(*) > 1;

-- 4. DB 반영 지연을 대략 확인합니다. issued_at은 API 요청 시각이므로
-- 테스트 구간(약 30초)과 비슷한 폭이면 정상이고, 실제 저장 완료 시각은 워커 로그로 확인해야 합니다.
SELECT
    MIN(issued_at) AS first_issued_at,
    MAX(issued_at) AS last_issued_at,
    TIMESTAMPDIFF(SECOND, MIN(issued_at), MAX(issued_at)) AS issued_span_seconds
FROM issuance
WHERE coupon_id = @coupon_id
  AND member_id BETWEEN @first_member_id AND @last_member_id;

-- 테스트 데이터 정리(재실행 전): 아래를 직접 실행하고, Redis 키도 함께 초기화하세요.
--   redis-cli SET coupon:<coupon_id>:stock 100000
--   redis-cli DEL coupon:<coupon_id>:users coupon:<coupon_id>:sold_out
-- DELETE FROM issuance WHERE coupon_id = @coupon_id AND member_id BETWEEN @first_member_id AND @last_member_id;
