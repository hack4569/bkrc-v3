/**
 * 쿠폰 발급·사용 흐름에서 던지는 비즈니스 예외 모음.
 * <p>모두 BusinessException 을 상속해 ApiControllerAdvice 가 ProblemDetail 로 변환한다.
 * 주의: 이 패키지는 다른 coupon 하위 패키지(soldout, dlt 등)에 의존하지 않게 유지해야 순환 의존이 생기지 않는다.
 */
package bkrc.chaptersofu.application.coupon.exception;
