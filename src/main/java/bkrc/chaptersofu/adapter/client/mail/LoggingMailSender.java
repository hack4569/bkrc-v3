package bkrc.chaptersofu.adapter.client.mail;

import bkrc.chaptersofu.application.log.OperationLogRecorder;
import bkrc.chaptersofu.application.required.email.MailMessage;
import bkrc.chaptersofu.application.required.email.MailSender;
import bkrc.chaptersofu.domain.log.LogType;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * 실제로 메일을 보내지 않고 발송 내용을 로그로만 남기는 MailSender 구현.
 *
 * <p>목적: SMTP 계정이나 외부 발송 서비스 없이 가입 → 이벤트 → 메일 핸들러 흐름 전체를 개발·검증하기 위함이다.
 * 개발 중 실제 사용자에게 메일이 나가는 사고도 막는다.
 *
 * <p>발송 결과는 공통 로그(operation_log)에 직접 기록한다. 성공하면 SUCCESS, 예외가 나면 FAILED 를 남긴다.
 * 주의: 기록을 공통 상위 클래스로 묶지 않았으므로, 실제 발송 구현(SMTP 등)을 추가할 때는 같은 기록 코드를 그 구현에도 넣어야 한다.
 *
 * <p>app.mail.sender 가 없거나 "logging"이면 이 구현이 등록된다. 실제 발송 구현을 추가할 때는
 * 그 구현에 havingValue="smtp" 같은 다른 값을 주어 둘 중 하나만 빈으로 등록되게 한다.
 *
 * <p>제목·본문 문구는 MailTemplate 이 MailMessage 의 템플릿 종류와 변수로 만든다. 실제 발송 구현을 추가할 때도
 * 같은 MailTemplate 을 주입받으면 로그로 확인한 문구와 실제 발송 문구가 같아진다.
 *
 * <p>주의: 수신 주소는 개인정보이므로 마스킹해서 남긴다. 본문도 INFO 로 남기므로 템플릿에서 개인정보(로그인 ID 등)를 가려서 만든다.
 */
@Slf4j
@Component
@ConditionalOnProperty(name = "app.mail.sender", havingValue = "logging", matchIfMissing = true)
@RequiredArgsConstructor
public class LoggingMailSender implements MailSender {

    private final MailTemplate mailTemplate;
    private final OperationLogRecorder operationLogRecorder;

    @Override
    public void send(MailMessage message) {
        String action = message.template().name();
        // toString() 은 수신 주소·템플릿 변수를 원문으로 출력하므로, 개인정보를 가린 기록용 JSON 을 쓴다.
        String detail = message.toLogDetail();
        try {
            // 템플릿 변수가 빠졌으면 render 가 예외를 던져 잘못된 문구가 "발송됨"으로 기록되지 않게 한다.
            MailTemplate.Rendered rendered = mailTemplate.render(message);
            log.info("MAIL_SENT(logging) to={} subject={}", message.maskedTo(), rendered.subject());
            log.info("MAIL_BODY(logging) to={}\n{}", message.maskedTo(), rendered.body());
        } catch (RuntimeException e) {
            // 실패를 기록한 뒤 같은 예외를 다시 던져 메시지 컨슈머의 재시도/DLQ 처리를 막지 않는다.
            operationLogRecorder.failed(LogType.MAIL, action, detail, e);
            throw e;
        }
        // 성공 기록은 발송이 끝난 뒤에만 남긴다. 발송 전에 남기면 실패해도 "완료"로 보이게 된다.
        operationLogRecorder.success(LogType.MAIL, action, detail);
    }
}
