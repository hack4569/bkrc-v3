package bkrc.chaptersofu.adapter.webapi;

import bkrc.chaptersofu.adapter.webapi.dto.CouponResponse;
import bkrc.chaptersofu.application.coupon.dto.CreateCouponRequest;
import bkrc.chaptersofu.application.coupon.dto.IssuanceResponse;
import bkrc.chaptersofu.application.coupon.provided.CouponFinder;
import bkrc.chaptersofu.application.coupon.provided.CouponRegister;
import bkrc.chaptersofu.domain.coupon.Coupon;
import bkrc.chaptersofu.domain.coupon.Issuance;
import bkrc.chaptersofu.domain.coupon.IssuanceStatus;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 쿠폰 API가 포트(CouponFinder/CouponRegister) 결과를 응답 DTO로 올바르게 변환하는지 검증한다.
 *
 * <p>인증(@AuthenticationPrincipal)·JSON 직렬화는 범위 밖이므로 컨트롤러 메서드를 직접 호출한다.
 * MemberCoupon 제거 이후 발급 내역은 Issuance 기준이며, 다운로드 응답의 id 는 Kafka 워커가 비동기로 저장하기 전이라 null 이다.
 */
class CouponApiTest {
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 11, 28, 12, 0);

    private final CouponFinder couponFinder = mock(CouponFinder.class);
    private final CouponRegister couponRegister = mock(CouponRegister.class);
    private final CouponApi api = new CouponApi(couponFinder, couponRegister);

    private final Coupon coupon = new Coupon("쿠폰", 10, 1, 7, NOW, NOW, 1L);

    @Test
    void 다운로드하면_아직_저장되지_않은_발급_내역을_응답한다() {
        // download 는 Redis 예약 후 Kafka 로 넘기므로 Issuance 의 id 가 아직 없다.
        when(couponRegister.download(1L, 10L)).thenReturn(new Issuance(10L, 1L, NOW, NOW.plusDays(7)));

        IssuanceResponse response = api.download(1L, 10L);

        assertThat(response.getId()).isNull();
        assertThat(response.getCouponId()).isEqualTo(1L);
        assertThat(response.getMemberId()).isEqualTo(10L);
        assertThat(response.getStatus()).isEqualTo(IssuanceStatus.ISSUED);
        assertThat(response.getExpiresAt()).isEqualTo(NOW.plusDays(7));
    }

    @Test
    void 쿠폰을_생성하면_201과_쿠폰_정보를_응답한다() {
        CreateCouponRequest request = new CreateCouponRequest("쿠폰", 10, 7, NOW);
        when(couponRegister.createCoupon(request)).thenReturn(coupon);

        ResponseEntity<CouponResponse> response = api.create(request);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(response.getBody()).isEqualTo(CouponResponse.from(coupon));
    }

    @Test
    void 보유_쿠폰은_발급_내역마다_쿠폰_이름을_채워_응답한다() {
        when(couponFinder.getMine(10L)).thenReturn(List.of(issued(100L)));
        when(couponFinder.getCoupon(1L)).thenReturn(coupon);

        assertThat(api.mine(10L))
                .extracting(CouponResponse.Issued::issuanceId, CouponResponse.Issued::name)
                .containsExactly(tuple(100L, "쿠폰"));
    }

    @Test
    void 쿠폰을_사용하면_사용_처리된_발급_내역을_응답한다() {
        Issuance used = issued(100L);
        used.markUsed(NOW.plusHours(1));
        when(couponRegister.use(100L, 10L)).thenReturn(used);
        when(couponFinder.getCoupon(1L)).thenReturn(coupon);

        CouponResponse.Issued response = api.use(100L, 10L);

        assertThat(response.status()).isEqualTo(IssuanceStatus.USED);
        assertThat(response.usedAt()).isEqualTo(NOW.plusHours(1));
    }

    // 저장이 끝난(=id 가 있는) 발급 내역. Issuance 는 IDENTITY 전략이라 전체 생성자로 id 를 직접 지정한다.
    private Issuance issued(Long id) {
        return new Issuance(10L, 1L, IssuanceStatus.ISSUED, NOW, NOW.plusDays(7), null, id);
    }
}
