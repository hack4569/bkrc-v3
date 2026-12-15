package bkrc.chaptersofu.adapter.messaging.handler;

import bkrc.chaptersofu.application.log.OperationLogRecorder;
import bkrc.chaptersofu.application.required.email.EmailEventHandler;
import bkrc.chaptersofu.application.required.email.MailMessage;
import bkrc.chaptersofu.application.required.email.MailSender;
import bkrc.chaptersofu.application.required.email.MailTemplateType;
import bkrc.chaptersofu.application.required.event.Event;
import bkrc.chaptersofu.application.required.event.EventType;
import bkrc.chaptersofu.application.required.event.payload.MemberWithdrawEventPayload;
import bkrc.chaptersofu.domain.log.LogType;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.Map;

/**
 * 회원탈퇴 이벤트(MEMBER_WITHDRAW)를 받아 회원 탈퇴 완료 메일을 발송한다.
 *
 * <p>회원가입 핸들러(MemberJoinEmailEventHandler)와 같은 구조다. 이 클래스는 수신자·메일 종류·템플릿 변수만 정하고,
 * 제목·본문 문구와 로그인 ID 가리기는 MailTemplate 이 맡는다.
 *
 * <p>주의
 * <ul>
 *   <li>email 필드 추가 전에 발행된 메시지나 이메일이 없는 기존 회원은 발송을 건너뛴다. 예외를 던지면 재시도할수록
 *       같은 실패만 반복되므로 정상 처리(ACK)로 끝낸다.</li>
 *   <li>같은 메시지가 다시 전달되면 메일도 다시 나간다. 중복 발송 방지(발송 이력 테이블)는 아직 없다.</li>
 * </ul>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class MemberWithdrawEmailEventHandler implements EmailEventHandler<MemberWithdrawEventPayload> {

    // 이메일이 없어 발송하지 않은 경우는 MailSender(발송 결과 기록 포함)까지 가지 않으므로 여기서 직접 SKIPPED 를 기록한다.
    private final OperationLogRecorder operationLogRecorder;

    @Override
    public void handle(Event<MemberWithdrawEventPayload> event, MailSender mailSender) {
        MemberWithdrawEventPayload payload = event.getPayload();
        if (payload.getEmail() == null || payload.getEmail().isBlank()) {
            // loginId 는 개인을 식별할 수 있어 로그에 원문으로 남기지 않는다. 추적은 memberId 로 한다.
            log.info("MAIL_SKIPPED reason=no-email event=MEMBER_WITHDRAW memberId={}", payload.getMemberId());
            operationLogRecorder.skipped(LogType.MAIL, MailTemplateType.MEMBER_WITHDRAW.name(), null, "no-email");
            return;
        }
        // 로그인 ID 는 원래 값을 넘기고, 가리는 처리는 문구를 만드는 템플릿이 맡는다.
        mailSender.send(new MailMessage(payload.getEmail(), MailTemplateType.MEMBER_WITHDRAW,
                Map.of(MailTemplateType.LOGIN_ID, payload.getLoginId())));
    }

    @Override
    public boolean supports(Event<MemberWithdrawEventPayload> event) {
        return event.getType() == EventType.MEMBER_WITHDRAW;
    }
}
