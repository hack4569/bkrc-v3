package bkrc.chaptersofu.application.coupon.dto;

import bkrc.chaptersofu.domain.coupon.Coupon;
import lombok.Getter;

import java.time.LocalDateTime;
import java.util.Objects;
@Getter
public class CouponResponse {

    private final long id;
    private final String name;
    private final int totalQuantity;
    private final int validityDays;
    private final LocalDateTime startsAt;

    public CouponResponse(
            long id,
            String name,
            int totalQuantity,
            int validityDays,
            LocalDateTime startsAt
    ) {
        this.id = id;
        this.name = name;
        this.totalQuantity = totalQuantity;
        this.validityDays = validityDays;
        this.startsAt = startsAt;
    }

    public static CouponResponse from(Coupon coupon) {
        return new CouponResponse(
                Objects.requireNonNull(coupon.getCouponId()),
                coupon.getName(),
                coupon.getTotalQuantity(),
                coupon.getValidityDays(),
                coupon.getStartsAt()
        );
    }
}
