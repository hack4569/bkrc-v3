package bkrc.chaptersofu.adapter.messaging.handler;

import bkrc.chaptersofu.application.log.OperationLogRecorder;
import bkrc.chaptersofu.application.required.email.EmailEventHandler;
import bkrc.chaptersofu.application.required.email.MailMessage;
import bkrc.chaptersofu.application.required.email.MailSender;
import bkrc.chaptersofu.application.required.email.MailTemplateType;
import bkrc.chaptersofu.application.required.event.Event;
import bkrc.chaptersofu.application.required.event.EventType;
import bkrc.chaptersofu.application.required.event.payload.MemberJoinEventPayload;
import lombok.RequiredArgsConstructor;
import bkrc.chaptersofu.domain.log.LogType;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.Map;

/**
 * 회원가입 이벤트(MEMBER_JOIN)를 받아 가입 환영 메일을 발송한다.
 *
 * <p>발송 수단은 MailSender 포트에 맡기므로, 이 클래스는 "누구에게 어떤 종류(템플릿)의 메일을 어떤 값으로 보낼지"만 책임진다.
 * 제목·본문 문구는 MailTemplate(adapter)이 만들므로 문구를 바꿀 때 이 클래스는 고치지 않는다.
 *
 * <p>주의
 * <ul>
 *   <li>email 필드 추가 전에 발행된 메시지나 이메일이 없는 회원은 발송을 건너뛴다. 예외를 던지면 재시도할수록
 *       같은 실패만 반복되므로 정상 처리(ACK)로 끝낸다.</li>
 *   <li>같은 메시지가 다시 전달되면 메일도 다시 나간다. 중복 발송 방지(발송 이력 테이블)는 아직 없다.</li>
 * </ul>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class MemberJoinEmailEventHandler implements EmailEventHandler<MemberJoinEventPayload> {

    // 이메일이 없어 발송하지 않은 경우는 MailSender(발송 결과 기록 포함)까지 가지 않으므로 여기서 직접 SKIPPED 를 기록한다.
    private final OperationLogRecorder operationLogRecorder;

    @Override
    public void handle(Event<MemberJoinEventPayload> event, MailSender mailSender) {
        MemberJoinEventPayload payload = event.getPayload();
        if (payload.getEmail() == null || payload.getEmail().isBlank()) {
            // loginId 는 개인을 식별할 수 있어 로그에 원문으로 남기지 않는다. 추적은 memberId 로 한다.
            log.info("MAIL_SKIPPED reason=no-email memberId={}", payload.getMemberId());
            operationLogRecorder.skipped(LogType.MAIL, MailTemplateType.MEMBER_JOIN.name(), null, "no-email");
            return;
        }
        // 로그인 ID 는 원래 값을 넘기고, 가리는 처리(u*****3)는 문구를 만드는 템플릿이 맡는다.
        mailSender.send(new MailMessage(payload.getEmail(), MailTemplateType.MEMBER_JOIN,
                Map.of(MailTemplateType.LOGIN_ID, payload.getLoginId())));
    }

    @Override
    public boolean supports(Event<MemberJoinEventPayload> event) {
        return event.getType() == EventType.MEMBER_JOIN;
    }
}
