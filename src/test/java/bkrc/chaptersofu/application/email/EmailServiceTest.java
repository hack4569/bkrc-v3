package bkrc.chaptersofu.application.email;

import bkrc.chaptersofu.application.required.email.EmailEventHandler;
import bkrc.chaptersofu.application.required.email.EmailService;
import bkrc.chaptersofu.application.required.email.MailSender;
import bkrc.chaptersofu.application.required.event.Event;
import bkrc.chaptersofu.application.required.event.EventPayload;
import bkrc.chaptersofu.application.required.event.EventType;
import bkrc.chaptersofu.domain.common.shared.EventHandlerException;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

class EmailServiceTest {
    private final MailSender mailSender = mock(MailSender.class);

    @SuppressWarnings("unchecked")
    @Test
    void 지원하는_핸들러에_이벤트를_전달한다() {
        EmailEventHandler<EventPayload> unsupported = mock(EmailEventHandler.class);
        EmailEventHandler<EventPayload> supported = mock(EmailEventHandler.class);
        Event<EventPayload> event = Event.of(EventType.MEMBER_JOIN, mock(EventPayload.class));
        when(unsupported.supports(event)).thenReturn(false);
        when(supported.supports(event)).thenReturn(true);

        new EmailService(List.of(unsupported, supported), mailSender).handleEvent(event);

        // 핸들러는 MailSender 를 직접 주입받지 않고 EmailService 가 넘겨주는 구현체로 발송한다.
        verify(supported).handle(event, mailSender);
        verify(unsupported, never()).handle(any(), any());
    }

    @Test
    void 지원하는_핸들러가_없으면_예외가_발생한다() {
        Event<EventPayload> event = Event.of(EventType.MEMBER_JOIN, mock(EventPayload.class));
        EmailService service = new EmailService(List.of(), mailSender);

        assertThatThrownBy(() -> service.handleEvent(event))
                .isInstanceOf(EventHandlerException.class);
    }
}
