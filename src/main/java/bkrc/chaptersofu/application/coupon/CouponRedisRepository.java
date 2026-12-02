package bkrc.chaptersofu.application.coupon;

import bkrc.chaptersofu.application.support.CacheMetrics;
import bkrc.chaptersofu.application.coupon.soldout.SoldOutProperties;
import bkrc.chaptersofu.domain.common.shared.DataSerializer;
import bkrc.chaptersofu.domain.common.shared.ErrorCode;
import bkrc.chaptersofu.domain.coupon.Coupon;
import bkrc.chaptersofu.domain.coupon.CouponException;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Repository;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Supplier;

import static bkrc.chaptersofu.application.support.RedisLuaSupport.*;

@Repository
@RequiredArgsConstructor
@Slf4j
public class CouponRedisRepository {
    private static final int MAX_RETRIES = 50;
    private static final long WAIT_BACKOFF_MS = 20L;
    private static final long LOCK_TTL_MS = 3_000L;
    private final CacheMetrics cacheMetrics;
    private final RedisScript<List> lookupScript = listLuaScript("redis/coupon/cache-single-flight-swr.lua");
    // 쿠폰 관련 Lua 스크립트는 모두 classpath 의 redis/coupon/ 아래에 둔다.
    // 주의: ClassPathResource 는 파일이 없어도 생성 시점에는 실패하지 않고, 스크립트를 처음 실행할 때 예외가 나므로 경로 오타를 조심해야 한다.
    private final RedisScript<Long> releaseLockScript = longLuaScript("redis/coupon/release-lock.lua");
    private final RedisScript<Long> issueScript = longLuaScript("redis/coupon/issue.lua");

    private final StringRedisTemplate redisTemplate;
    private final CouponCacheProperties couponCacheProperties;
    private final SoldOutProperties soldOutProperties;
    private final ExecutorService backgroundExecutor = Executors.newFixedThreadPool(4, runnable -> {
        Thread thread = new Thread(runnable, "coupon-cache-swr-refresh");
        thread.setDaemon(true);
        return thread;
    });

    public Coupon getCouponOrLoad(long id, Supplier<Coupon> loader) {
        return getOrLoad(
                "coupon:" + id + ":issue",
                "coupon:" + id + ":issue:lock",
                loader
        );
    }

    private Coupon getOrLoad(String cacheKey, String lockKey, Supplier<Coupon> loader) {
        String token = UUID.randomUUID().toString();

        for (int attempts = 0; attempts < MAX_RETRIES; attempts++) {
            long now = Instant.now().toEpochMilli();
            List<String> result = runForStrings(
                    redisTemplate,
                    lookupScript,
                    List.of(cacheKey, lockKey),
                    now, couponCacheProperties.getFreshMs(), token, LOCK_TTL_MS
            );
            switch (result.get(0)) {
                case "HIT" -> {
                    cacheMetrics.incrementCouponCacheHit();
                    return deserializeCoupon(cacheKey, result.get(1));
                }
                case "STALE_REFRESH" -> {
                    cacheMetrics.incrementCouponCacheHit();
                    backgroundExecutor.execute(() -> {
                        try {
                            fillCache(cacheKey, lockKey, token, loader);
                        } catch (Exception e) {
                            log.warn("백그라운드 SWR 갱신 실패 (key={}): {}", cacheKey, e.getMessage());
                        }
                    });
                    return deserializeCoupon(cacheKey, result.get(1));
                }
                case "LOAD" -> {
                    return fillCache(cacheKey, lockKey, token, loader);
                }
                case "WAIT" -> waitBackoff();
                default -> {
                }
            }
        }
        throw new IllegalStateException("쿠폰 캐시 채우기 timeout (key=" + cacheKey + ")");
    }

    private Coupon fillCache(
            String cacheKey,
            String lockKey,
            String token,
            Supplier<Coupon> loader
    ) {
        try {
            cacheMetrics.incrementCouponDbRead();
            Coupon response = loader.get();
            // DataSerializer는 직렬화 실패 시 예외 대신 null을 반환한다.
            // Map.of는 null 값을 허용하지 않아 NPE가 나므로, 그 전에 명시적으로 서버 오류로 변환한다.
            String serialized = DataSerializer.serialize(response);
            if (serialized == null) {
                throw new CouponException(ErrorCode.SERVER_ERROR, "쿠폰 캐시 직렬화 실패 (key=" + cacheKey + ")");
            }
            redisTemplate.<String, String>opsForHash().putAll(
                    cacheKey,
                    Map.of(
                            "value", serialized,
                            "fetchedAtMs", String.valueOf(Instant.now().toEpochMilli())
                    )
            );
            redisTemplate.expire(cacheKey, Duration.ofMillis(couponCacheProperties.getTtlMs()));
            return response;
        } finally {
            // 직렬화 실패 등 예외가 나도 락은 반드시 해제해 다른 요청이 LOAD를 재시도할 수 있게 한다.
            runForLong(redisTemplate, releaseLockScript, List.of(lockKey), token);
        }
    }

    /**
     * 캐시에 저장된 JSON을 Coupon으로 역직렬화한다.
     * ObjectMapper를 직접 의존하지 않고 공용 유틸(DataSerializer)을 사용해 직렬화 설정(JavaTimeModule 등)을 한 곳에서 관리한다.
     * 주의: DataSerializer는 실패 시 null을 반환하므로, null이 호출자에게 전파되지 않도록 여기서 예외로 변환한다.
     */
    private Coupon deserializeCoupon(String cacheKey, String json) {
        Coupon coupon = DataSerializer.deserialize(json, Coupon.class);
        if (coupon == null) {
            throw new CouponException(ErrorCode.SERVER_ERROR, "쿠폰 캐시 역직렬화 실패 (key=" + cacheKey + ")");
        }
        return coupon;
    }
    private void waitBackoff() {
        try {
            Thread.sleep(WAIT_BACKOFF_MS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    public long tryIssue(long couponId, long userId) {
        return runForLong(
                redisTemplate,
                issueScript,
                List.of(
                        "coupon:" + couponId + ":stock",
                        "coupon:" + couponId + ":users",
                        "coupon:" + couponId + ":sold_out",
                        "coupon:reconcile:recent"
                ),
                userId, soldOutProperties.getTtlSeconds(),
                System.currentTimeMillis(),
                couponId
        );
    }

    public void initStock(long couponId, int totalQuantity) {
        redisTemplate.opsForValue().set("coupon:" + couponId + ":stock", String.valueOf(totalQuantity));
    }
}
