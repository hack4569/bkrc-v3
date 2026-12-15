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
public class MemberJoinEventPayload implements EventPayload {
    private Long memberId;
    private String loginId;
    // 가입 환영 메일 수신 주소(정규화된 값). 이 필드 추가 전에 발행된 메시지에는 없으므로 null 일 수 있다.
    // 주의: 개인정보이므로 로그에 그대로 남기지 않는다(MailMessage.maskedTo 사용).
    private String email;
    private LocalDateTime created;
}
