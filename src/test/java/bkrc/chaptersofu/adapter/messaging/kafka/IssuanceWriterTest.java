package bkrc.chaptersofu.adapter.messaging.kafka;

import bkrc.chaptersofu.application.coupon.required.IssuanceRequested;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

/**
 * Kafka 재전송(at-least-once) 상황에서 쿠폰 발급 메시지가 멱등하게 저장되는지 검증한다.
 *
 * <p>RabbitMQ 기반 CouponIssueConsumerTest 를 대체한다. 동시 재전송으로 유니크 제약(uk_issuance_member_coupon)이
 * 터졌을 때 "이미 저장된 발급"이면 성공으로 삼키고, 그렇지 않으면 예외를 전파해 재시도/DLT 로 보내야 한다.
 * 실제 트랜잭션·DB 제약은 범위 밖이며 IssuanceTransactionalWriter 를 mock 으로 격리한다.
 */
class IssuanceWriterTest {
    private static final LocalDateTime ISSUED_AT = LocalDateTime.of(2026, 11, 28, 12, 0);
    private static final IssuanceRequested EVENT =
            new IssuanceRequested(1L, 10L, ISSUED_AT, ISSUED_AT.plusDays(7));

    private IssuanceTransactionalWriter transactionalWriter;
    private IssuanceWriter writer;

    @BeforeEach
    void setUp() {
        transactionalWriter = mock(IssuanceTransactionalWriter.class);
        writer = new IssuanceWriter(transactionalWriter);
    }

    @Test
    void 신규_발급_메시지는_저장을_위임한다() {
        writer.write(EVENT);

        verify(transactionalWriter).insertAndIncrement(EVENT);
        verify(transactionalWriter, never()).isAlreadyApplied(any());
    }

    @Test
    void 유니크_제약_위반이어도_이미_저장된_발급이면_성공으로_처리한다() {
        // 같은 메시지가 동시에 두 번 소비되면 한쪽은 제약 위반이 나지만, 결과적으로 1건 저장되었으므로 정상이다.
        doThrow(new DataIntegrityViolationException("duplicate")).when(transactionalWriter).insertAndIncrement(EVENT);
        when(transactionalWriter.isAlreadyApplied(EVENT)).thenReturn(true);

        assertThatCode(() -> writer.write(EVENT)).doesNotThrowAnyException();
    }

    @Test
    void 제약_위반인데_저장된_발급이_없으면_예외를_전파한다() {
        // 중복이 아닌 다른 제약 위반(NOT NULL 등)을 삼키면 발급이 조용히 유실되므로 재시도/DLT 로 넘겨야 한다.
        DataIntegrityViolationException violation = new DataIntegrityViolationException("not null");
        doThrow(violation).when(transactionalWriter).insertAndIncrement(EVENT);
        when(transactionalWriter.isAlreadyApplied(EVENT)).thenReturn(false);

        assertThatThrownBy(() -> writer.write(EVENT)).isSameAs(violation);
    }
}
