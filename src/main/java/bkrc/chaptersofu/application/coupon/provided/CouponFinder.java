package bkrc.chaptersofu.application.coupon.provided;

import bkrc.chaptersofu.domain.coupon.Coupon;
import bkrc.chaptersofu.domain.coupon.Issuance;

import java.util.List;

public interface CouponFinder {
    Coupon getCoupon(Long couponId);

    // MemberCoupon 제거 이후 회원 보유 쿠폰은 Kafka 워커가 저장한 Issuance 로 조회한다.
    // 주의: 발급은 비동기이므로 download 직후에는 아직 목록에 없을 수 있다.
    List<Issuance> getMine(Long memberId);
}
