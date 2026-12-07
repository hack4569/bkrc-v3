package bkrc.chaptersofu.application.coupon;

import bkrc.chaptersofu.application.coupon.exception.AlreadyIssuedException;
import bkrc.chaptersofu.application.coupon.exception.SoldOutException;
import bkrc.chaptersofu.application.coupon.required.CouponRepository;
import bkrc.chaptersofu.domain.common.shared.ErrorCode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * issue.lua 결과 코드(1=성공, 0=매진, -1=중복)를 도메인 예외로 변환하는 규칙을 검증한다.
 *
 * <p>기존 CouponRedisRepositoryTest 가 검증하던 "결과 코드 → 예외" 규칙이 CouponService 로 옮겨졌기 때문에 여기서 검증한다.
 * 클라이언트는 ErrorCode(EC3/EC7)로 분기하므로 예외 타입뿐 아니라 ErrorCode 까지 확인한다.
 */
class CouponServiceTest {
    private CouponRedisRepository couponRedisRepository;
    private CouponService service;

    @BeforeEach
    void setUp() {
        couponRedisRepository = mock(CouponRedisRepository.class);
        service = new CouponService(mock(CouponRepository.class), couponRedisRepository,
                new CouponCacheProperties(10_000L, 1_000L, 0L));
    }

    @Test
    void 발급_스크립트가_성공하면_예외_없이_끝난다() {
        when(couponRedisRepository.tryIssue(1L, 10L)).thenReturn(1L);

        assertThatCode(() -> service.tryIssue(1L, 10L)).doesNotThrowAnyException();
    }

    @Test
    void 재고가_없으면_품절_예외를_던진다() {
        when(couponRedisRepository.tryIssue(1L, 10L)).thenReturn(0L);

        SoldOutException exception = catchThrowableOfType(SoldOutException.class, () -> service.tryIssue(1L, 10L));

        assertThat(exception.getErrorCode()).isEqualTo(ErrorCode.COUPON_OUT_OF_STOCK);
    }

    @Test
    void 이미_발급받은_회원이면_중복_발급_예외를_던진다() {
        when(couponRedisRepository.tryIssue(1L, 10L)).thenReturn(-1L);

        AlreadyIssuedException exception =
                catchThrowableOfType(AlreadyIssuedException.class, () -> service.tryIssue(1L, 10L));

        assertThat(exception.getErrorCode()).isEqualTo(ErrorCode.COUPON_ALREADY_ISSUED);
    }

    @Test
    void 정의되지_않은_결과_코드는_서버_오류로_처리한다() {
        // 스크립트가 바뀌어 새 코드가 생겼는데 성공으로 처리하면 재고 없이 발급될 수 있으므로 반드시 실패해야 한다.
        when(couponRedisRepository.tryIssue(1L, 10L)).thenReturn(99L);

        assertThatThrownBy(() -> service.tryIssue(1L, 10L)).isInstanceOf(IllegalStateException.class);
    }
}
