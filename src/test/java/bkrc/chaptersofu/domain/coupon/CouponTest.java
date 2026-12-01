package bkrc.chaptersofu.domain.coupon;

import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Coupon 도메인 테스트.
 *
 * <p>리팩토링 후 Coupon 은 게시기간/유효기간/활성 여부 대신 "총 수량 + 발급 시작 시각(startsAt) + 발급 후 유효 일수"만 가진다.
 * 따라서 다운로드 가능 여부는 isBookingOpen(발급 시작 시각 도달 여부)으로만 검증한다.
 * 주의: 재고 차감·품절 판단은 Redis Lua(issue.lua)가 담당하므로 이 테스트의 범위가 아니다.
 */
class CouponTest {
    private final LocalDateTime 기준시각 = LocalDateTime.of(2026, 10, 12, 12, 0);

    @Test
    void 쿠폰을_생성하면_발급수량은_0이고_입력값이_그대로_저장된다() {
        Coupon coupon = new Coupon("테스트 쿠폰", 100, 7, 기준시각);

        assertThat(coupon.getName()).isEqualTo("테스트 쿠폰");
        assertThat(coupon.getTotalQuantity()).isEqualTo(100);
        assertThat(coupon.getIssuedQuantity()).isZero();
        assertThat(coupon.getValidityDays()).isEqualTo(7);
        assertThat(coupon.getStartsAt()).isEqualTo(기준시각);
        // 생성 시각은 편의 생성자에서 현재 시각으로 채워지므로 null 이 아니어야 DB nullable=false 제약을 통과한다.
        assertThat(coupon.getCreatedAt()).isNotNull();
        // ID 는 DB IDENTITY 로 채번되므로 저장 전에는 null 이다.
        assertThat(coupon.getCouponId()).isNull();
    }

    @Test
    void 발급_시작_시각_이후에는_발급할_수_있다() {
        Coupon coupon = 쿠폰(기준시각);

        assertThat(coupon.isBookingOpen(기준시각.plusSeconds(1))).isTrue();
    }

    @Test
    void 발급_시작_시각_정각에도_발급할_수_있다() {
        // isBookingOpen 은 !now.isBefore(startsAt) 이므로 경계 시각을 포함해야 한다. 선착순 오픈 직후 요청이 거절되면 안 된다.
        Coupon coupon = 쿠폰(기준시각);

        assertThat(coupon.isBookingOpen(기준시각)).isTrue();
    }

    @Test
    void 발급_시작_시각_이전에는_발급할_수_없다() {
        Coupon coupon = 쿠폰(기준시각);

        assertThat(coupon.isBookingOpen(기준시각.minusNanos(1))).isFalse();
    }

    @Test
    void 발급_시작_시각이_없으면_항상_발급할_수_있다() {
        // starts_at 컬럼은 nullable 이며, null 은 "오픈 시각 제한 없음"으로 해석한다.
        Coupon coupon = 쿠폰(null);

        assertThat(coupon.isBookingOpen(기준시각)).isTrue();
    }

    private Coupon 쿠폰(LocalDateTime 발급시작시각) {
        return new Coupon("테스트 쿠폰", 100, 7, 발급시작시각);
    }
}
