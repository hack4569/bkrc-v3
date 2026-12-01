package bkrc.chaptersofu.application.coupon.provided;

import bkrc.chaptersofu.application.coupon.dto.CreateCouponRequest;
import bkrc.chaptersofu.domain.coupon.Coupon;
import bkrc.chaptersofu.domain.coupon.Issuance;

public interface CouponRegister {
    Coupon createCoupon(CreateCouponRequest request);
    Issuance download(Long couponId, Long memberId);

    // MemberCoupon 대신 발급 내역(Issuance)의 ID 로 쿠폰을 사용한다.
    Issuance use(Long issuanceId, Long memberId);
}
