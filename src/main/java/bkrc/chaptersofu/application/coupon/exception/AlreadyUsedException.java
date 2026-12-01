package bkrc.chaptersofu.application.coupon.exception;

import bkrc.chaptersofu.domain.common.shared.BusinessException;
import bkrc.chaptersofu.domain.common.shared.ErrorCode;

/**
 * 이미 사용(USED) 상태인 발급 내역을 다시 사용하려 할 때 발생하는 예외.
 *
 * <p>"이미 사용한 쿠폰" 응답과 의미가 같으므로 기존 COUPON_ALREADY_USED(409, EC5)를 재사용한다.
 * BusinessException 을 상속하므로 ApiControllerAdvice 가 ProblemDetail 로 변환한다.
 *
 * <p>주의: 상태 검사와 markUsed 사이에 동시 요청이 들어오면 둘 다 검사를 통과할 수 있다.
 * 이 예외만으로 중복 사용이 완전히 막히지 않으므로 낙관적 락(@Version) 등 DB 수준 보호가 함께 필요하다.
 */
public class AlreadyUsedException extends BusinessException {

    public AlreadyUsedException() {
        super(ErrorCode.COUPON_ALREADY_USED);
    }

    // 재사용 시도를 발급 내역 단위로 추적할 수 있도록 식별자를 남긴다.
    public AlreadyUsedException(long issuanceId) {
        super(ErrorCode.COUPON_ALREADY_USED, "issuanceId=" + issuanceId);
    }
}
