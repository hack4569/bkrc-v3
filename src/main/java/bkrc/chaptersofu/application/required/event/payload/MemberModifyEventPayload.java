package bkrc.chaptersofu.application.required.event.payload;

import bkrc.chaptersofu.application.required.event.EventPayload;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

@Getter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class MemberModifyEventPayload implements EventPayload {
    private Long memberId;
    private String loginId;
    // 알림 메일 수신 주소. 이 필드 추가 전에 발행된 메시지나 이메일이 없는 기존 회원은 null 일 수 있다.
    // 주의: 개인정보이므로 로그에 그대로 남기지 않는다(MailMessage.maskedTo 사용).
    private String email;
    private LocalDateTime updated;
}
