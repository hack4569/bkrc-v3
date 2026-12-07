package bkrc.chaptersofu.adapter.messaging.kafka;

import bkrc.chaptersofu.application.coupon.required.CouponRepository;
import bkrc.chaptersofu.application.coupon.required.IssuanceRepository;
import bkrc.chaptersofu.application.coupon.required.IssuanceRequested;
import bkrc.chaptersofu.domain.coupon.Issuance;
import bkrc.chaptersofu.domain.coupon.IssuanceStatus;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * 발급 메시지를 Issuance 저장 + 쿠폰 발급 수량 증가로 옮기는 규칙을 검증한다.
 *
 * <p>@Transactional 동작과 incrementIssuedQuantity 쿼리 자체는 범위 밖이다(포트를 mock 으로 대체).
 * 주의: 메시지의 userId 는 Issuance.memberId 로 저장되어야 한다.
 */
class IssuanceTransactionalWriterTest {
    private static final LocalDateTime ISSUED_AT = LocalDateTime.of(2026, 11, 28, 12, 0);
    private static final IssuanceRequested EVENT =
            new IssuanceRequested(1L, 10L, ISSUED_AT, ISSUED_AT.plusDays(7));

    private IssuanceRepository issuanceRepository;
    private CouponRepository couponRepository;
    private IssuanceTransactionalWriter writer;

    @BeforeEach
    void setUp() {
        issuanceRepository = mock(IssuanceRepository.class);
        couponRepository = mock(CouponRepository.class);
        writer = new IssuanceTransactionalWriter(issuanceRepository, couponRepository);
    }

    @Test
    void 처음_받은_발급은_발급_내역을_저장하고_발급_수량을_올린다() {
        when(issuanceRepository.existsByMemberIdAndCouponId(10L, 1L)).thenReturn(false);

        writer.insertAndIncrement(EVENT);

        ArgumentCaptor<Issuance> captor = ArgumentCaptor.forClass(Issuance.class);
        verify(issuanceRepository).save(captor.capture());
        Issuance saved = captor.getValue();
        assertThat(saved.getMemberId()).isEqualTo(10L);
        assertThat(saved.getCouponId()).isEqualTo(1L);
        assertThat(saved.getStatus()).isEqualTo(IssuanceStatus.ISSUED);
        // 만료 시각은 발급 요청 시 계산된 값을 그대로 저장해야 사용 검증과 일치한다.
        assertThat(saved.getExpiresAt()).isEqualTo(ISSUED_AT.plusDays(7));
        verify(couponRepository).incrementIssuedQuantity(1L);
    }

    @Test
    void 이미_저장된_발급은_다시_저장하지_않고_수량도_올리지_않는다() {
        // 재전송 메시지로 issued_quantity 가 이중 증가하면 남은 수량 표시가 실제보다 적어진다.
        when(issuanceRepository.existsByMemberIdAndCouponId(10L, 1L)).thenReturn(true);

        writer.insertAndIncrement(EVENT);

        verify(issuanceRepository, never()).save(any());
        verifyNoInteractions(couponRepository);
    }
}
