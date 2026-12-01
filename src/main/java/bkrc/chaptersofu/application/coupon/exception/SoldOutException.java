package bkrc.chaptersofu.application.coupon.exception;

import bkrc.chaptersofu.domain.common.shared.BusinessException;
import bkrc.chaptersofu.domain.common.shared.ErrorCode;

/**
 * 품절 플래그(SoldOutState)가 켜진 쿠폰을 다운로드하려 할 때 발생하는 예외.
 *
 * <p>SoldOutState 는 Caffeine 로컬 캐시 + Redis 플래그로 구성된 application 계층의 fast-path 이므로
 * domain 패키지가 아닌 application.coupon 에 둔다.
 * Redis Lua 스크립트에서 재고 소진(-4)으로 실패하는 경우와 클라이언트 입장에서 의미가 같으므로
 * 동일한 ErrorCode(COUPON_OUT_OF_STOCK, 409, EC7)를 재사용해 클라이언트 분기를 하나로 유지한다.
 * BusinessException 을 상속하므로 ApiControllerAdvice 가 ProblemDetail 로 변환한다.
 *
 * <p>주의: 품절 이후 트래픽이 몰리는 hot path 에서 대량으로 발생할 수 있는 예외다.
 * 이 예외를 ERROR 레벨이나 스택트레이스 포함으로 로깅하면 로그 폭증이 생길 수 있으므로 피해야 한다.
 */
public class SoldOutException extends BusinessException {

    public SoldOutException() {
        super(ErrorCode.COUPON_OUT_OF_STOCK);
    }

    // 운영 중 어떤 쿠폰이 fast-path 에서 차단됐는지 추적이 필요할 때 사용한다.
    public SoldOutException(long couponId) {
        super(ErrorCode.COUPON_OUT_OF_STOCK, "couponId=" + couponId + ", fastPath=soldOut");
    }
}
