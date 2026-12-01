package bkrc.chaptersofu.application.coupon.soldout;

import bkrc.chaptersofu.application.support.CacheMetrics;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.github.benmanes.caffeine.cache.LoadingCache;
import org.springframework.stereotype.Component;

import java.time.Duration;

@Component
public class SoldOutState {

    private static final long MAX_TRACKED_COUPONS = 1_000L;

    private final CacheMetrics cacheMetrics;
    private final LoadingCache<Long, Boolean> soldOutCache;

    public SoldOutState(
            SoldOutRedisRepository soldOutRedisRepository,
            CacheMetrics cacheMetrics,
            SoldOutProperties soldOutProperties
    ) {
        this.cacheMetrics = cacheMetrics;
        this.soldOutCache = Caffeine.newBuilder()
                .expireAfterWrite(Duration.ofMillis(soldOutProperties.getFastPathTtlMs()))
                .maximumSize(MAX_TRACKED_COUPONS)
                .build(couponId -> {
                    cacheMetrics.incrementSoldOutRedisExists();
                    return soldOutRedisRepository.isFlagged(couponId);
                });
    }

    public boolean isSoldOut(long couponId) {
        Boolean cached = soldOutCache.get(couponId);
        boolean soldOut = cached != null && cached;
        if (soldOut) {
            cacheMetrics.incrementSoldOutFastPathHit();
        }
        return soldOut;
    }
}
