package bkrc.chaptersofu.application.coupon.exception;

import bkrc.chaptersofu.domain.common.shared.BusinessException;
import bkrc.chaptersofu.domain.common.shared.ErrorCode;

import java.time.LocalDateTime;

/**
 * 쿠폰 오픈 시각(Coupon.startsAt) 이전에 다운로드를 시도했을 때 발생하는 예외.
 *
 * <p>CouponModifyService.download() 의 오픈 시각 검사에서 던지므로, SoldOutException 과 같은
 * application.coupon.exception 패키지에 둔다.
 * BusinessException 을 상속하므로 ApiControllerAdvice 가 ProblemDetail(409, errorCode=EC10)로 변환한다.
 *
 * <p>주의: 오픈 직전에는 요청이 몰리며 이 예외가 대량으로 발생할 수 있다.
 * 요청마다 ERROR 레벨이나 스택트레이스를 포함해 로깅하면 로그가 폭증하므로 피해야 한다.
 */
public class NotStartedException extends BusinessException {

    public NotStartedException() {
        super(ErrorCode.COUPON_NOT_STARTED);
    }

    // 어떤 쿠폰이 언제 오픈 예정인데 미리 요청됐는지 추적이 필요할 때 사용한다.
    public NotStartedException(long couponId, LocalDateTime startsAt) {
        super(ErrorCode.COUPON_NOT_STARTED, "couponId=" + couponId + ", startsAt=" + startsAt);
    }
}
