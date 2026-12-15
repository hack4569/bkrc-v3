package bkrc.chaptersofu.application.required.email;

import java.util.Map;
import java.util.Objects;

/**
 * 발송할 메일 한 통. 발송 수단(SMTP, SES 등)과 무관한 값만 담아 MailSender 구현을 바꿔도 호출부가 바뀌지 않게 한다.
 *
 * <p>제목·본문 문구를 직접 담지 않고 템플릿 종류와 템플릿 변수만 담는다. 실제 문구는 MailSender 구현이
 * MailTemplate 으로 만들어 내므로, 문구 변경이 핸들러(호출부)에 퍼지지 않는다.
 *
 * @param to        수신 주소
 * @param template  메일 종류(템플릿)
 * @param variables 템플릿에 채울 값. 키는 MailTemplateType 의 상수를 사용한다.
 */
public record MailMessage(String to, MailTemplateType template, Map<String, String> variables) {

    public MailMessage {
        // 수신자·템플릿 없는 메일은 발송 단계에서 실패하므로 생성 시점에 바로 막는다.
        Objects.requireNonNull(to, "to");
        Objects.requireNonNull(template, "template");
        Objects.requireNonNull(variables, "variables");
        // 외부에서 넘긴 Map 이 나중에 바뀌어도 메시지 내용이 달라지지 않도록 불변 복사본으로 보관한다.
        // 주의: Map.copyOf 는 null 키·값을 허용하지 않으므로 변수 값이 null 이면 여기서 NullPointerException 이 난다.
        variables = Map.copyOf(variables);
    }

    /**
     * 로그용으로 수신 주소를 가린 값을 돌려준다. 예: user@example.com → u***@example.com
     * 이메일은 개인정보이므로 로그·예외 메시지에는 항상 이 값을 사용한다.
     */
    public String maskedTo() {
        int at = to.indexOf('@');
        if (at <= 0) {
            // '@'가 없거나 맨 앞이면 형식이 이상한 주소다. 일부라도 노출하지 않도록 전부 가린다.
            return "***";
        }
        return to.charAt(0) + "***" + to.substring(at);
    }
}
