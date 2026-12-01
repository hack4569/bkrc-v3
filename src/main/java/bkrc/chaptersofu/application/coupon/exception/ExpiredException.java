package bkrc.chaptersofu.application.coupon.exception;

import bkrc.chaptersofu.domain.common.shared.BusinessException;
import bkrc.chaptersofu.domain.common.shared.ErrorCode;

/**
 * 만료된 발급 내역을 사용하려 할 때 발생하는 예외.
 *
 * <p>상태가 EXPIRED 인 경우와, 상태는 ISSUED 지만 만료 시각이 지난 경우(배치 반영 전) 모두 이 예외로 처리한다.
 * 기존 "유효기간이 아님" 응답과 의미가 같으므로 COUPON_NOT_VALID(409, EC6)를 재사용한다.
 * BusinessException 을 상속하므로 ApiControllerAdvice 가 ProblemDetail 로 변환한다.
 *
 * <p>주의: 만료 판단 시각은 호출 측 now 기준이므로, 서버 시간대가 다르면 경계 시각에서 판단이 어긋날 수 있다.
 */
public class ExpiredException extends BusinessException {

    public ExpiredException() {
        super(ErrorCode.COUPON_NOT_VALID);
    }

    // 어떤 발급 내역이 언제 만료 판정됐는지 추적할 수 있도록 식별자를 남긴다.
    public ExpiredException(long issuanceId) {
        super(ErrorCode.COUPON_NOT_VALID, "issuanceId=" + issuanceId);
    }
}
