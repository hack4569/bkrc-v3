package bkrc.chaptersofu.adapter.messaging.handler;

import bkrc.chaptersofu.application.log.OperationLogRecorder;
import bkrc.chaptersofu.application.required.email.MailMessage;
import bkrc.chaptersofu.application.required.email.MailSender;
import bkrc.chaptersofu.application.required.email.MailTemplateType;
import bkrc.chaptersofu.application.required.event.Event;
import bkrc.chaptersofu.application.required.event.EventType;
import bkrc.chaptersofu.domain.log.LogType;
import bkrc.chaptersofu.application.required.event.payload.MemberModifyEventPayload;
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
 * MemberModifyEmailEventHandler 단위 테스트.
 *
 * <p>검증: MEMBER_MODIFY 지원 여부, 회원정보 변경 알림 메일 위임(수신자·템플릿 종류·로그인 ID 변수), 이메일이 없을 때 예외 없이 건너뛰기,
 * MailSender 예외 전파(컨슈머 재시도/DLQ 에 맡기는 설계).
 * 발송 결과 기록 연동(이메일 없음 → SKIPPED 기록, 이메일 있으면 핸들러는 기록하지 않음).
 * <p>범위 밖: 중복 발송 방지(미구현), 실제 SMTP 발송, RabbitMQ 재시도 설정.
 */
class MemberModifyEmailEventHandlerTest {

    private static final LocalDateTime UPDATED = LocalDateTime.of(2026, 12, 15, 10, 0);

    private final MailSender mailSender = mock(MailSender.class);
    // 공통 로그 기록은 이 테스트의 관심사가 아니므로 mock 으로 격리한다.
    private final OperationLogRecorder operationLogRecorder = mock(OperationLogRecorder.class);
    private final MemberModifyEmailEventHandler handler = new MemberModifyEmailEventHandler(operationLogRecorder);

    @Test
    void 회원수정_이벤트를_지원한다() {
        assertThat(handler.supports(event(EventType.MEMBER_MODIFY, payload("user@example.com")))).isTrue();
    }

    @ParameterizedTest
    @EnumSource(value = EventType.class, names = "MEMBER_MODIFY", mode = EnumSource.Mode.EXCLUDE)
    void 회원수정_외_이벤트는_지원하지_않는다(EventType type) {
        assertThat(handler.supports(event(type, payload("user@example.com")))).isFalse();
    }

    @Test
    void 이메일이_있으면_회원정보_변경_알림_메일을_한_번_발송한다() {
        handler.handle(event(EventType.MEMBER_MODIFY, payload("user@example.com")), mailSender);

        ArgumentCaptor<MailMessage> captor = ArgumentCaptor.forClass(MailMessage.class);
        verify(mailSender, times(1)).send(captor.capture());
        MailMessage sent = captor.getValue();
        assertThat(sent.to()).isEqualTo("user@example.com");
        assertThat(sent.template()).isEqualTo(MailTemplateType.MEMBER_MODIFY);
        // 가리는 처리는 MailTemplate 책임이므로 핸들러는 원래 로그인 ID 를 그대로 넘겨야 한다.
        assertThat(sent.variables()).containsExactlyEntriesOf(java.util.Map.of(MailTemplateType.LOGIN_ID, "tester01"));
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", "  "})
    void 이메일이_없거나_공백이면_예외_없이_발송을_건너뛴다(String email) {
        // email 필드 추가 전 메시지·이메일 없는 기존 회원은 재시도해도 같은 실패만 반복되므로 정상 종료(ACK)해야 한다.
        assertThatCode(() -> handler.handle(event(EventType.MEMBER_MODIFY, payload(email)), mailSender))
                .doesNotThrowAnyException();

        verifyNoInteractions(mailSender);
    }

    @Test
    void 발송_실패_예외는_삼키지_않고_전파한다() {
        // 예외를 삼키면 컨슈머가 ACK 하여 메일이 유실된다. 재시도/DLQ 처리를 위해 그대로 던져야 한다.
        RuntimeException failure = new IllegalStateException("mail down");
        doThrow(failure).when(mailSender).send(any(MailMessage.class));

        assertThatThrownBy(() -> handler.handle(event(EventType.MEMBER_MODIFY, payload("user@example.com")), mailSender))
                .isSameAs(failure);
    }

    @Test
    void 이메일이_있으면_핸들러는_기록하지_않는다() {
        // 성공/실패 기록은 MailSender(LoggingMailSender) 책임이다. 핸들러도 기록하면 한 발송이 두 번 기록된다.
        handler.handle(event(EventType.MEMBER_MODIFY, payload("user@example.com")), mailSender);

        verifyNoInteractions(operationLogRecorder);
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", "  "})
    void 이메일이_없으면_SKIPPED_를_한_번_기록하고_발송하지_않는다(String email) {
        // MailSender 까지 가지 않으므로 기록이 남으려면 핸들러가 직접 SKIPPED 를 남겨야 한다.
        handler.handle(event(EventType.MEMBER_MODIFY, payload(email)), mailSender);

        verify(operationLogRecorder, times(1))
                .skipped(LogType.MAIL, "MEMBER_MODIFY", null, "no-email");
        verifyNoMoreInteractions(operationLogRecorder);
        verifyNoInteractions(mailSender);
    }

    // Event.of 는 Event<EventPayload> 를 돌려주므로 핸들러 제네릭 타입에 맞추기 위해 캐스팅한다(LikeEventHandlerTest 와 동일).
    @SuppressWarnings("unchecked")
    private Event<MemberModifyEventPayload> event(EventType type, MemberModifyEventPayload payload) {
        return (Event<MemberModifyEventPayload>) (Event<?>) Event.of(type, payload);
    }

    private MemberModifyEventPayload payload(String email) {
        return MemberModifyEventPayload.builder()
                .memberId(1L)
                .loginId("tester01")
                .email(email)
                .updated(UPDATED)
                .build();
    }
}
