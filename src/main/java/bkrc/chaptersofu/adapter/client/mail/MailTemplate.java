package bkrc.chaptersofu.adapter.client.mail;

import bkrc.chaptersofu.application.required.email.MailMessage;
import bkrc.chaptersofu.application.required.email.MailTemplateType;
import org.springframework.stereotype.Component;

/**
 * 메일 종류(MailTemplateType)와 변수로 실제 제목·본문 문구를 만든다.
 *
 * <p>MailSender 구현(현재 LoggingMailSender)이 주입받아 사용한다. 문구를 이 클래스 한 곳에 모아 두면
 * 발송 수단을 바꾸거나(SMTP 등) 문구를 바꿀 때 서로 영향을 주지 않는다.
 *
 * <p>주의: 본문에 들어가는 로그인 ID 는 가려서 출력한다(예: user123 → u*****3). 본문이 로그에도 남기 때문이다.
 */
@Component
public class MailTemplate {

    /**
     * 템플릿으로 만든 메일 제목과 본문.
     */
    public record Rendered(String subject, String body) {
    }

    public Rendered render(MailMessage message) {
        // switch 식은 enum 값이 추가됐는데 문구를 만들지 않으면 컴파일 오류가 나므로, 템플릿 누락을 배포 전에 잡을 수 있다.
        return switch (message.template()) {
            case MEMBER_JOIN -> new Rendered(
                    "회원가입을 축하드립니다",
                    mask(required(message, MailTemplateType.LOGIN_ID)) + "님 회원가입을 진심으로 축하드립니다."
            );
            // 변경 내용(비밀번호)은 문구에 넣지 않는다. 본인이 바꾸지 않았다면 바로 알아채고 대응할 수 있도록 안내 문장을 함께 둔다.
            case MEMBER_MODIFY -> new Rendered(
                    "회원정보가 변경되었습니다",
                    mask(required(message, MailTemplateType.LOGIN_ID)) + "님 회원정보가 정상적으로 변경되었습니다. "
                            + "본인이 변경하지 않았다면 고객센터로 문의해 주세요."
            );
            case MEMBER_WITHDRAW -> new Rendered(
                    "회원 탈퇴가 완료되었습니다",
                    mask(required(message, MailTemplateType.LOGIN_ID)) + "님 회원 탈퇴가 정상적으로 처리되었습니다. "
                            + "그동안 이용해 주셔서 감사합니다."
            );
        };
    }

    // 템플릿에 필요한 변수가 없으면 "null님" 같은 잘못된 메일이 나가므로 발송 전에 실패시킨다(호출부 버그).
    private String required(MailMessage message, String key) {
        String value = message.variables().get(key);
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("메일 템플릿 변수가 없습니다. template=" + message.template() + ", key=" + key);
        }
        return value;
    }

    /**
     * 첫 글자와 마지막 글자만 남기고 가운데를 '*'로 가린다.
     * 예: 이영학 → 이*학, user123 → u*****3, ab → a*, a → *
     * 주의: 두 글자 이하는 마지막 글자까지 남기면 사실상 전부 노출되므로 첫 글자만 남기거나 전부 가린다.
     */
    static String mask(String value) {
        int length = value.length();
        if (length <= 1) {
            return "*";
        }
        if (length == 2) {
            return value.charAt(0) + "*";
        }
        return value.charAt(0) + "*".repeat(length - 2) + value.charAt(length - 1);
    }
}
