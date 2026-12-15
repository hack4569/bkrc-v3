package bkrc.chaptersofu.application.required.email;

/**
 * 메일 발송 출력 포트.
 *
 * <p>application/핸들러는 이 인터페이스에만 의존하고, 실제 발송 수단은 adapter 의 구현체가 정한다.
 * 현재 구현은 실제로 보내지 않고 로그만 남기는 LoggingMailSender 다. SMTP·SES 구현을 추가할 때는
 * 같은 프로퍼티(app.mail.sender)로 구현체를 고르도록 맞춘다.
 *
 * <p>주의: 메시지 컨슈머는 같은 메시지를 다시 받을 수 있으므로(at-least-once), 구현체가 아닌 호출부에서
 * 중복 발송 방지를 책임져야 한다(아직 미구현).
 */
public interface MailSender {

    /**
     * 메일을 발송한다. 실패하면 예외를 던져 메시지 컨슈머의 재시도/DLQ 처리에 맡긴다.
     */
    void send(MailMessage message);
}
