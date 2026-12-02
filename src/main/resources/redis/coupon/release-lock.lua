-- KEYS[1]: 쿠폰 캐시 single-flight 락 키
-- ARGV[1]: 락을 획득할 때 저장한 토큰
-- 반환: 1=해제 성공, 0=내 락이 아님(이미 만료되었거나 다른 요청이 재획득함)
-- GET 과 DEL 을 한 스크립트로 묶어 원자적으로 처리한다.
-- 주의: 토큰 비교 없이 DEL 하면 TTL 만료 후 다른 요청이 새로 잡은 락까지 지워 single-flight 가 깨진다.
if redis.call('GET', KEYS[1]) == ARGV[1] then
    return redis.call('DEL', KEYS[1])
end

return 0
