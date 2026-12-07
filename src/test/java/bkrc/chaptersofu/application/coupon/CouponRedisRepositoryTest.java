package bkrc.chaptersofu.application.coupon;

import bkrc.chaptersofu.application.coupon.soldout.SoldOutProperties;
import bkrc.chaptersofu.application.support.CacheMetrics;
import bkrc.chaptersofu.domain.common.shared.DataSerializer;
import bkrc.chaptersofu.domain.coupon.Coupon;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.HashOperations;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.data.redis.core.script.RedisScript;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * CouponRedisRepository 가 Lua 스크립트에 올바른 키·인자를 넘기고, 캐시 조회 결과(HIT/LOAD)를 올바르게 처리하는지 검증한다.
 *
 * <p>StringRedisTemplate 을 mock 으로 대체하므로 issue.lua / cache-single-flight-swr.lua 스크립트 자체의
 * 원자성·경계 동작(재고 0, 중복, 품절 플래그)은 검증하지 않는다. 그 검증에는 실제 Redis(Testcontainers 등)가 필요하다.
 * Lua 결과 코드를 예외로 바꾸는 규칙은 CouponService 의 책임이므로 CouponServiceTest 에서 검증한다.
 */
class CouponRedisRepositoryTest {
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 11, 28, 12, 0);
    private static final long CACHE_TTL_MS = 10_000L;

    private StringRedisTemplate redisTemplate;
    private CacheMetrics cacheMetrics;
    private CouponRedisRepository repository;

    @BeforeEach
    void setUp() {
        redisTemplate = mock(StringRedisTemplate.class);
        cacheMetrics = mock(CacheMetrics.class);
        repository = new CouponRedisRepository(
                cacheMetrics,
                redisTemplate,
                new CouponCacheProperties(CACHE_TTL_MS, 1_000L, 0L),
                new SoldOutProperties(60L, 1_000L)
        );
    }

    @Test
    @SuppressWarnings("unchecked")
    void 발급_시도는_쿠폰별_재고_회원_품절_키와_대사_인덱스를_넘긴다() {
        when(redisTemplate.execute(any(RedisScript.class), anyList(), any(Object[].class))).thenReturn(1L);

        long result = repository.tryIssue(1L, 10L);

        assertThat(result).isEqualTo(1L);
        // issue.lua 의 KEYS 순서(stock, users, sold_out, reconcile_index)와 어긋나면 엉뚱한 키를 차감하게 된다.
        verify(redisTemplate).execute(any(RedisScript.class),
                eq(List.of("coupon:1:stock", "coupon:1:users", "coupon:1:sold_out", "coupon:reconcile:recent")),
                any(Object[].class));
    }

    @Test
    @SuppressWarnings("unchecked")
    void 재고_초기화는_총수량을_재고_키에_기록한다() {
        ValueOperations<String, String> values = mock(ValueOperations.class);
        when(redisTemplate.opsForValue()).thenReturn(values);

        repository.initStock(1L, 100);

        verify(values).set("coupon:1:stock", "100");
    }

    @Test
    @SuppressWarnings("unchecked")
    void 캐시_HIT이면_DB를_조회하지_않고_캐시된_쿠폰을_반환한다() {
        Coupon cached = new Coupon("캐시 쿠폰", 100, 0, 7, NOW, NOW, 1L);
        when(redisTemplate.execute(any(RedisScript.class), anyList(), any(Object[].class)))
                .thenReturn(List.of("HIT", DataSerializer.serialize(cached)));
        Supplier<Coupon> loader = mock(Supplier.class);

        Coupon coupon = repository.getCouponOrLoad(1L, loader);

        assertThat(coupon.getCouponId()).isEqualTo(1L);
        assertThat(coupon.getName()).isEqualTo("캐시 쿠폰");
        verifyNoInteractions(loader);
        verify(cacheMetrics).incrementCouponCacheHit();
    }

    @Test
    @SuppressWarnings("unchecked")
    void 캐시_LOAD이면_DB에서_읽어_TTL과_함께_캐시하고_락을_해제한다() {
        Coupon loaded = new Coupon("DB 쿠폰", 100, 0, 7, NOW, NOW, 1L);
        HashOperations<String, Object, Object> hash = mock(HashOperations.class);
        when(redisTemplate.opsForHash()).thenReturn(hash);
        // 첫 실행은 조회 스크립트(List 반환), 두 번째는 락 해제 스크립트(Long 반환)다.
        when(redisTemplate.execute(any(RedisScript.class), anyList(), any(Object[].class)))
                .thenReturn(List.of("LOAD"))
                .thenReturn(1L);

        Coupon coupon = repository.getCouponOrLoad(1L, () -> loaded);

        assertThat(coupon).isSameAs(loaded);
        verify(hash).putAll(eq("coupon:1:issue"), argThat((Map<Object, Object> m) -> m.containsKey("value")));
        verify(redisTemplate).expire("coupon:1:issue", Duration.ofMillis(CACHE_TTL_MS));
        // 락을 해제하지 않으면 다른 요청이 락 TTL 동안 WAIT 에 묶인다.
        verify(redisTemplate).execute(any(RedisScript.class), eq(List.of("coupon:1:issue:lock")), any(Object[].class));
        verify(cacheMetrics).incrementCouponDbRead();
    }
}
