package bkrc.chaptersofu.application.coupon.required;

import java.time.LocalDateTime;

/**
 * 쿠폰 발급 요청 메시지. 발급 포트(IssuanceRequestPublisher)의 시그니처에 쓰이므로 application 계층이 소유한다.
 * <p>주의: Kafka 메시지 본문으로 그대로 직렬화된다. 필드명/생성자를 바꾸면 이미 발행된 메시지와 DLT payload 역직렬화가 깨질 수 있다.
 */
public class IssuanceRequested {

    private final long couponId;
    private final long userId;
    private final LocalDateTime issuedAt;
    private final LocalDateTime expiresAt;

    public IssuanceRequested(
            long couponId,
            long userId,
            LocalDateTime issuedAt,
            LocalDateTime expiresAt
    ) {
        this.couponId = couponId;
        this.userId = userId;
        this.issuedAt = issuedAt;
        this.expiresAt = expiresAt;
    }

    public long getCouponId() {
        return couponId;
    }

    public long getUserId() {
        return userId;
    }

    public LocalDateTime getIssuedAt() {
        return issuedAt;
    }

    public LocalDateTime getExpiresAt() {
        return expiresAt;
    }
}
