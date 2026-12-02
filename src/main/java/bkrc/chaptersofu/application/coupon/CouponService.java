package bkrc.chaptersofu.application.coupon;

import bkrc.chaptersofu.application.coupon.dto.CreateCouponRequest;
import bkrc.chaptersofu.application.coupon.exception.AlreadyIssuedException;
import bkrc.chaptersofu.application.coupon.exception.SoldOutException;
import bkrc.chaptersofu.application.coupon.required.CouponRepository;
import bkrc.chaptersofu.domain.coupon.Coupon;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.Objects;

@Component
@Slf4j
@RequiredArgsConstructor
public class CouponService {
    private final CouponRepository couponRepository;
    private final CouponRedisRepository couponRedisRepository;
    private final CouponCacheProperties cacheProperties;

    public Coupon getCoupon(long id) {
        return couponRedisRepository.getCouponOrLoad(id, () -> {
            simulateLoadLatency();
            return couponRepository.findById(id).orElseThrow(() -> new IllegalArgumentException("Coupon not found: " + id));
        });
    }

    // DB 조회 지연 시뮬레이션. 인터럽트되면 플래그를 복구하고 중단한다.
    private void simulateLoadLatency() {
        try {
            Thread.sleep(cacheProperties.getSimulatedLoadLatencyMs());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    public void tryIssue(long couponId, long userId) {
        long result = couponRedisRepository.tryIssue(couponId, userId);
        if (result == 1L) {
            return;
        }
        if (result == 0L) {
            throw new SoldOutException();
        }
        if (result == -1L) {
            throw new AlreadyIssuedException();
        }
        throw new IllegalStateException("예상치 못한 Lua 결과");
    }


}
