package bkrc.chaptersofu.application.coupon.exception;

import bkrc.chaptersofu.domain.common.shared.BusinessException;
import bkrc.chaptersofu.domain.common.shared.ErrorCode;

/**
 * 발급 내역(Issuance)을 찾을 수 없을 때 발생하는 예외.
 *
 * <p>CouponModifyService.use() 에서 조회 실패 시 던지므로 application.coupon.exception 패키지에 둔다.
 * 기존 보유 쿠폰 조회 실패와 의미가 같으므로 MEMBER_COUPON_NOT_FOUND(404, EC4)를 재사용한다.
 * BusinessException 을 상속하므로 ApiControllerAdvice 가 ProblemDetail 로 변환한다.
 *
 * <p>주의: 메서드 참조(IssuanceNotFoundException::new)로 쓰이므로 인자 없는 생성자를 반드시 유지해야 한다.
 */
public class IssuanceNotFoundException extends BusinessException {

    public IssuanceNotFoundException() {
        super(ErrorCode.MEMBER_COUPON_NOT_FOUND);
    }

    // 운영 로그에서 어떤 발급 내역 조회가 실패했는지 추적할 수 있도록 식별자를 남긴다.
    public IssuanceNotFoundException(long issuanceId) {
        super(ErrorCode.MEMBER_COUPON_NOT_FOUND, "issuanceId=" + issuanceId);
    }
}
