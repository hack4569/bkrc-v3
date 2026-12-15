package bkrc.chaptersofu.adapter.messaging.handler;

import bkrc.chaptersofu.application.required.email.MailMessage;
import bkrc.chaptersofu.application.required.email.MailSender;
import bkrc.chaptersofu.application.required.email.MailTemplateType;
import bkrc.chaptersofu.application.required.event.Event;
import bkrc.chaptersofu.application.required.event.EventType;
import bkrc.chaptersofu.application.required.event.payload.MemberWithdrawEventPayload;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * MemberWithdrawEmailEventHandler 단위 테스트.
 *
 * <p>검증: MEMBER_WITHDRAW 지원 여부, 탈퇴 완료 메일 위임(수신자·템플릿 종류·로그인 ID 변수), 이메일이 없을 때 예외 없이 건너뛰기,
 * MailSender 예외 전파(컨슈머 재시도/DLQ 에 맡기는 설계).
 * <p>범위 밖: 중복 발송 방지(미구현), 실제 SMTP 발송, RabbitMQ 재시도 설정.
 */
class MemberWithdrawEmailEventHandlerTest {

    private static final LocalDateTime WITHDRAWN_AT = LocalDateTime.of(2026, 12, 15, 10, 0);

    private final MailSender mailSender = mock(MailSender.class);
    private final MemberWithdrawEmailEventHandler handler = new MemberWithdrawEmailEventHandler();

    @Test
    void 회원탈퇴_이벤트를_지원한다() {
        assertThat(handler.supports(event(EventType.MEMBER_WITHDRAW, payload("user@example.com")))).isTrue();
    }

    @ParameterizedTest
    @EnumSource(value = EventType.class, names = "MEMBER_WITHDRAW", mode = EnumSource.Mode.EXCLUDE)
    void 회원탈퇴_외_이벤트는_지원하지_않는다(EventType type) {
        assertThat(handler.supports(event(type, payload("user@example.com")))).isFalse();
    }

    @Test
    void 이메일이_있으면_탈퇴_완료_메일을_한_번_발송한다() {
        handler.handle(event(EventType.MEMBER_WITHDRAW, payload("user@example.com")), mailSender);

        ArgumentCaptor<MailMessage> captor = ArgumentCaptor.forClass(MailMessage.class);
        verify(mailSender, times(1)).send(captor.capture());
        MailMessage sent = captor.getValue();
        assertThat(sent.to()).isEqualTo("user@example.com");
        assertThat(sent.template()).isEqualTo(MailTemplateType.MEMBER_WITHDRAW);
        // 가리는 처리는 MailTemplate 책임이므로 핸들러는 원래 로그인 ID 를 그대로 넘겨야 한다.
        assertThat(sent.variables()).containsExactlyEntriesOf(java.util.Map.of(MailTemplateType.LOGIN_ID, "tester01"));
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", "  "})
    void 이메일이_없거나_공백이면_예외_없이_발송을_건너뛴다(String email) {
        // email 필드 추가 전 메시지·이메일 없는 기존 회원은 재시도해도 같은 실패만 반복되므로 정상 종료(ACK)해야 한다.
        assertThatCode(() -> handler.handle(event(EventType.MEMBER_WITHDRAW, payload(email)), mailSender))
                .doesNotThrowAnyException();

        verifyNoInteractions(mailSender);
    }

    @Test
    void 발송_실패_예외는_삼키지_않고_전파한다() {
        // 예외를 삼키면 컨슈머가 ACK 하여 메일이 유실된다. 재시도/DLQ 처리를 위해 그대로 던져야 한다.
        RuntimeException failure = new IllegalStateException("mail down");
        doThrow(failure).when(mailSender).send(any(MailMessage.class));

        assertThatThrownBy(() -> handler.handle(event(EventType.MEMBER_WITHDRAW, payload("user@example.com")), mailSender))
                .isSameAs(failure);
    }

    // Event.of 는 Event<EventPayload> 를 돌려주므로 핸들러 제네릭 타입에 맞추기 위해 캐스팅한다(LikeEventHandlerTest 와 동일).
    @SuppressWarnings("unchecked")
    private Event<MemberWithdrawEventPayload> event(EventType type, MemberWithdrawEventPayload payload) {
        return (Event<MemberWithdrawEventPayload>) (Event<?>) Event.of(type, payload);
    }

    private MemberWithdrawEventPayload payload(String email) {
        return MemberWithdrawEventPayload.builder()
                .memberId(1L)
                .loginId("tester01")
                .email(email)
                .withdrawnAt(WITHDRAWN_AT)
                .build();
    }
}
