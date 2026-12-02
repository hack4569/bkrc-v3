package bkrc.chaptersofu.adapter.webapi.dto;

import bkrc.chaptersofu.domain.coupon.Coupon;
import bkrc.chaptersofu.domain.coupon.Issuance;
import bkrc.chaptersofu.domain.coupon.IssuanceStatus;

import java.time.LocalDateTime;

/**
 * 쿠폰 목록 응답.
 *
 * <p>Coupon 엔티티의 필드(총 수량, 발급 수량, 유효 일수, 오픈 시각)를 그대로 노출하되,
 * 클라이언트가 직접 계산하지 않도록 남은 수량(remainingQuantity)을 함께 내려준다.
 * createdAt 은 관리용 정보라 클라이언트 응답에서는 제외한다.
 *
 * <p>주의: 실제 발급 차감은 Redis 에서 먼저 일어나고 DB issuedQuantity 는 뒤늦게 반영될 수 있으므로
 * remainingQuantity 는 "참고용 근사치"다. 품절 여부의 최종 판단은 다운로드 API 결과(EC7)를 따라야 한다.
 */
public record CouponResponse(Long couponId, String name, int totalQuantity, int remainingQuantity,
                             int validityDays, LocalDateTime startsAt) {

    public static CouponResponse from(Coupon coupon) {
        // DB 값 불일치(issuedQuantity > totalQuantity)가 있더라도 음수 수량이 노출되지 않도록 0으로 보정한다.
        int remainingQuantity = Math.max(0, coupon.getTotalQuantity() - coupon.getIssuedQuantity());
        return new CouponResponse(coupon.getCouponId(), coupon.getName(), coupon.getTotalQuantity(),
                remainingQuantity, coupon.getValidityDays(), coupon.getStartsAt());
    }

    /**
     * 회원이 보유한 쿠폰(발급 내역) 응답.
     *
     * <p>MemberCoupon 제거 후 Issuance 기준으로 만든다. 만료 시각은 발급 시점에 계산되어
     * Issuance.expiresAt 에 저장되므로 응답에서 다시 계산하지 않는다(사용 검증과 같은 값을 보장).
     * 쿠폰 이름은 Issuance 에 없으므로 Coupon 을 함께 받아 채운다.
     */
    public record Issued(Long issuanceId, Long couponId, String name, IssuanceStatus status,
                         LocalDateTime issuedAt, LocalDateTime expiresAt, LocalDateTime usedAt) {

        public static Issued from(Issuance issuance, Coupon coupon) {
            return new Issued(issuance.getId(), issuance.getCouponId(), coupon.getName(), issuance.getStatus(),
                    issuance.getIssuedAt(), issuance.getExpiresAt(), issuance.getUsedAt());
        }
    }
}
