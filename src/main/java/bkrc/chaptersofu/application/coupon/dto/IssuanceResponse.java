package bkrc.chaptersofu.application.coupon.dto;

import bkrc.chaptersofu.domain.coupon.Issuance;
import bkrc.chaptersofu.domain.coupon.IssuanceStatus;
import lombok.AllArgsConstructor;
import lombok.Getter;

import java.time.LocalDateTime;

@Getter
@AllArgsConstructor
public class IssuanceResponse {

    private final Long id;
    private final long memberId;
    private final long couponId;
    private final IssuanceStatus status;
    private final LocalDateTime issuedAt;
    private final LocalDateTime expiresAt;
    private final LocalDateTime usedAt;

    public static IssuanceResponse from(Issuance issuance) {
        return new IssuanceResponse(
                issuance.getId(),
                issuance.getMemberId(),
                issuance.getCouponId(),
                issuance.getStatus(),
                issuance.getIssuedAt(),
                issuance.getExpiresAt(),
                issuance.getUsedAt()
        );
    }
}
