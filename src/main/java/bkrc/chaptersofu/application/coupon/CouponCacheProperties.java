package bkrc.chaptersofu.application.coupon;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "coupon.cache")
public class CouponCacheProperties {

    private final long ttlMs;
    private final long freshMs;
    private final long simulatedLoadLatencyMs;

    public CouponCacheProperties(long ttlMs, long freshMs, long simulatedLoadLatencyMs) {
        this.ttlMs = ttlMs;
        this.freshMs = freshMs;
        this.simulatedLoadLatencyMs = simulatedLoadLatencyMs;
    }

    public long getTtlMs() {
        return ttlMs;
    }

    public long getFreshMs() {
        return freshMs;
    }

    public long getSimulatedLoadLatencyMs() {
        return simulatedLoadLatencyMs;
    }
}
