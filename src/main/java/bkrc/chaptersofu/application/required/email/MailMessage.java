package bkrc.chaptersofu.application.required.email;

import bkrc.chaptersofu.domain.common.shared.DataSerializer;

import java.util.LinkedHashMap;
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

    /**
     * 발송 결과 기록(operation_log.detail)에 남길 JSON. 예: {"to":"u***@example.com","variableKeys":["loginId"]}
     *
     * <p>toString() 을 쓰지 않는 이유: record 의 toString 은 수신 주소·템플릿 변수(loginId 등)를 원문 그대로 출력하므로
     * 로그 테이블에 개인정보가 쌓인다. 또 필드가 추가되면 형식이 말없이 바뀌고, JSON 이 아니어서 SQL 로 꺼내 쓰기도 어렵다.
     * 그래서 남겨도 되는 값만 명시적으로 골라 JSON 으로 만든다.
     *
     * <p>주의
     * <ul>
     *   <li>템플릿 변수는 값이 아니라 키만 남긴다. 값에는 loginId 처럼 개인을 식별할 수 있는 정보가 들어간다.</li>
     *   <li>새 정보를 남기고 싶으면 이 메서드에 직접 추가한다. 추가하기 전에 개인정보인지 반드시 확인한다.</li>
     *   <li>같은 메시지는 항상 같은 문자열이 되도록 키 순서(LinkedHashMap)와 변수 키 순서(정렬)를 고정한다.</li>
     *   <li>직렬화에 실패하면 DataSerializer 가 null 을 돌려주며, detail 은 비어 있어도 되는 값이므로 그대로 둔다.</li>
     * </ul>
     */
    public String toLogDetail() {
        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("to", maskedTo());
        detail.put("variableKeys", variables.keySet().stream().sorted().toList());
        return DataSerializer.serialize(detail);
    }
}
