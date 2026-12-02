package bkrc.chaptersofu.application.coupon.exception;

import bkrc.chaptersofu.domain.common.shared.BusinessException;
import bkrc.chaptersofu.domain.common.shared.ErrorCode;

/**
 * 다른 사용자의 발급 내역(Issuance)을 사용하려 할 때 발생하는 예외.
 *
 * <p>응답은 의도적으로 "찾을 수 없음"(MEMBER_COUPON_NOT_FOUND, 404, EC4)과 동일하게 한다.
 * 이유: 403 을 주면 타인의 issuanceId 가 실제로 존재한다는 사실이 노출되어 ID 탐색에 악용될 수 있고,
 * 기존 use() 도 소유자 조건으로 조회해 404 를 반환했으므로 클라이언트 호환성이 유지된다.
 *
 * <p>주의: 클라이언트에는 구분되지 않으므로, 서버 측에서는 이 예외 클래스(또는 메시지)로
 * "없음"과 "소유자 아님"을 구분해 모니터링해야 한다.
 */
public class NotOwnerException extends BusinessException {

    public NotOwnerException() {
        super(ErrorCode.MEMBER_COUPON_NOT_FOUND);
    }

    // 타인 쿠폰 사용 시도를 추적할 수 있도록 발급 내역 ID와 요청 사용자 ID를 서버 로그용 메시지에 남긴다.
    public NotOwnerException(long issuanceId, long userId) {
        super(ErrorCode.MEMBER_COUPON_NOT_FOUND, "notOwner issuanceId=" + issuanceId + ", userId=" + userId);
    }
}
