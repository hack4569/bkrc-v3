package bkrc.chaptersofu.application.coupon.provided;

import bkrc.chaptersofu.adapter.webapi.CommonApiTest;
import bkrc.chaptersofu.application.coupon.exception.AlreadyUsedException;
import bkrc.chaptersofu.application.coupon.required.CouponRepository;
import bkrc.chaptersofu.application.coupon.exception.ExpiredException;
import bkrc.chaptersofu.application.coupon.exception.IssuanceNotFoundException;
import bkrc.chaptersofu.application.coupon.required.IssuanceRepository;
import bkrc.chaptersofu.application.coupon.exception.NotOwnerException;
import bkrc.chaptersofu.domain.common.shared.ErrorCode;
import bkrc.chaptersofu.domain.coupon.Coupon;
import bkrc.chaptersofu.domain.coupon.Issuance;
import bkrc.chaptersofu.domain.coupon.IssuanceStatus;
import jakarta.persistence.EntityManager;
import jakarta.transaction.Transactional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

/**
 * MemberCoupon 제거 후 쿠폰 사용(use)이 Issuance 기준으로 동작하는지 검증한다.
 */
@CommonApiTest
@Transactional
class CouponRegisterTest {
    @Autowired CouponRegister couponRegister;
    @Autowired CouponRepository couponRepository;
    @Autowired IssuanceRepository issuanceRepository;
    @Autowired EntityManager entityManager;

    private Long couponId;
    private Long issuanceId;

    @BeforeEach
    void setUp() {
        LocalDateTime now = LocalDateTime.now();
        couponId = couponRepository.save(new Coupon("테스트 쿠폰", 100, 7, now.minusDays(1))).getCouponId();
        issuanceId = issuanceRepository.save(new Issuance(10L, couponId, now, now.plusDays(7))).getId();
        entityManager.flush();
        entityManager.clear();
    }

    @Test
    void 소유한_쿠폰을_사용한다() {
        var result = couponRegister.use(issuanceId, 10L);

        assertThat(result.getId()).isEqualTo(issuanceId);
        assertThat(result.getStatus()).isEqualTo(IssuanceStatus.USED);
        assertThat(result.getUsedAt()).isNotNull();
    }

    @Test
    void 없는_발급_내역은_사용할_수_없다() {
        IssuanceNotFoundException exception = catchThrowableOfType(IssuanceNotFoundException.class,
                () -> couponRegister.use(-1L, 10L));

        assertThat(exception.getErrorCode()).isEqualTo(ErrorCode.MEMBER_COUPON_NOT_FOUND);
    }

    @Test
    void 다른_회원의_쿠폰은_사용할_수_없다() {
        NotOwnerException exception = catchThrowableOfType(NotOwnerException.class,
                () -> couponRegister.use(issuanceId, 20L));

        // 타인 쿠폰 존재 여부를 숨기기 위해 "찾을 수 없음"과 같은 코드여야 한다.
        assertThat(exception.getErrorCode()).isEqualTo(ErrorCode.MEMBER_COUPON_NOT_FOUND);
    }

    @Test
    void 사용한_쿠폰은_다시_사용할_수_없다() {
        couponRegister.use(issuanceId, 10L);

        AlreadyUsedException exception = catchThrowableOfType(AlreadyUsedException.class,
                () -> couponRegister.use(issuanceId, 10L));

        assertThat(exception.getErrorCode()).isEqualTo(ErrorCode.COUPON_ALREADY_USED);
    }

    @Test
    void 만료_시각이_지난_쿠폰은_사용할_수_없다() {
        // 상태는 ISSUED 지만 만료 시각이 지난 경우(만료 배치 반영 전)도 차단되는지 확인한다.
        LocalDateTime now = LocalDateTime.now();
        Long expiredId = issuanceRepository.save(
                new Issuance(30L, couponId, now.minusDays(8), now.minusDays(1))).getId();
        entityManager.flush();
        entityManager.clear();

        ExpiredException exception = catchThrowableOfType(ExpiredException.class,
                () -> couponRegister.use(expiredId, 30L));

        assertThat(exception.getErrorCode()).isEqualTo(ErrorCode.COUPON_NOT_VALID);
    }
}
