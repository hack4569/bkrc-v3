package bkrc.chaptersofu.application.coupon.exception;

import bkrc.chaptersofu.domain.common.shared.BusinessException;
import bkrc.chaptersofu.domain.common.shared.ErrorCode;

/**
 * 이미 같은 쿠폰을 발급받은 사용자가 다시 발급을 시도했을 때 발생하는 예외.
 *
 * <p>CouponService.tryIssue() 에서 Redis Lua 결과(-1, 발급 회원 Set 에 이미 존재)를 해석해 던지므로
 * 쿠폰 발급/사용 예외를 한곳에서 찾을 수 있도록 다른 쿠폰 예외와 함께 application.coupon.exception 패키지에 둔다.
 * Lua 의 -3 결과(CouponRedisRepository → CouponException)와 의미가 같으므로
 * 동일한 ErrorCode(COUPON_ALREADY_ISSUED, 409, EC3)를 재사용해 클라이언트 분기를 하나로 유지한다.
 * BusinessException 을 상속하므로 ApiControllerAdvice 가 ProblemDetail 로 변환한다.
 *
 * <p>주의: 버튼 연타·재시도로 정상 사용자에게도 자주 발생할 수 있는 예외다.
 * ERROR 레벨이나 스택트레이스 포함으로 로깅하면 로그가 불필요하게 늘어나므로 피해야 한다.
 */
public class AlreadyIssuedException extends BusinessException {

    public AlreadyIssuedException() {
        super(ErrorCode.COUPON_ALREADY_ISSUED);
    }

    // 중복 발급 시도를 쿠폰/사용자 단위로 추적할 수 있도록 식별자를 메시지에 남긴다.
    public AlreadyIssuedException(long couponId, long userId) {
        super(ErrorCode.COUPON_ALREADY_ISSUED, "couponId=" + couponId + ", userId=" + userId);
    }
}
