package bkrc.chaptersofu.application.coupon.provided;

import bkrc.chaptersofu.adapter.webapi.CommonApiTest;
import bkrc.chaptersofu.application.coupon.required.CouponRepository;
import bkrc.chaptersofu.application.coupon.required.IssuanceRepository;
import bkrc.chaptersofu.domain.coupon.Coupon;
import bkrc.chaptersofu.domain.coupon.Issuance;
import bkrc.chaptersofu.domain.coupon.IssuanceStatus;
import jakarta.persistence.EntityManager;
import jakarta.transaction.Transactional;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * MemberCoupon 제거 후 회원 보유 쿠폰 조회(getMine)가 Issuance 기준으로 동작하는지 검증한다.
 */
@CommonApiTest
@Transactional
class CouponFinderTest {
    @Autowired CouponFinder couponFinder;
    @Autowired CouponRepository couponRepository;
    @Autowired IssuanceRepository issuanceRepository;
    @Autowired EntityManager entityManager;

    @Test
    void 회원에게_발급된_쿠폰을_조회한다() {
        LocalDateTime now = LocalDateTime.now();
        Coupon coupon = couponRepository.save(new Coupon("테스트 쿠폰", 100, 7, now.minusDays(1)));
        Issuance saved = issuanceRepository.save(new Issuance(10L, coupon.getCouponId(), now, now.plusDays(7)));
        // 영속성 컨텍스트를 비워 실제 DB 조회 결과로 검증한다.
        entityManager.flush();
        entityManager.clear();

        var result = couponFinder.getMine(10L);

        assertThat(result).singleElement().satisfies(issued -> {
            assertThat(issued.getId()).isEqualTo(saved.getId());
            assertThat(issued.getCouponId()).isEqualTo(coupon.getCouponId());
            assertThat(issued.getStatus()).isEqualTo(IssuanceStatus.ISSUED);
            assertThat(issued.getUsedAt()).isNull();
        });
    }

    @Test
    void 최근_발급_순으로_조회한다() {
        LocalDateTime now = LocalDateTime.now();
        Coupon first = couponRepository.save(new Coupon("먼저 받은 쿠폰", 100, 7, null));
        Coupon second = couponRepository.save(new Coupon("나중에 받은 쿠폰", 100, 7, null));
        issuanceRepository.save(new Issuance(10L, first.getCouponId(), now.minusHours(1), now.plusDays(7)));
        issuanceRepository.save(new Issuance(10L, second.getCouponId(), now, now.plusDays(7)));
        entityManager.flush();
        entityManager.clear();

        var result = couponFinder.getMine(10L);

        assertThat(result).extracting(Issuance::getCouponId)
                .containsExactly(second.getCouponId(), first.getCouponId());
    }

    @Test
    void 발급_내역이_없으면_빈_목록을_반환한다() {
        assertThat(couponFinder.getMine(999L)).isEmpty();
    }
}
