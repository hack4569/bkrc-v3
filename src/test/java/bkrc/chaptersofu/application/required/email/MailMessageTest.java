package bkrc.chaptersofu.application.required.email;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.HashMap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * MailMessage 값 객체 단위 테스트.
 *
 * <p>검증: 필수 값(null) 거부, 템플릿 변수의 불변 복사, 로그용 수신 주소 마스킹(maskedTo).
 * <p>범위 밖: 이메일 형식 자체의 유효성 검증(MailMessage 책임이 아니며 가입 단계에서 처리한다).
 */
class MailMessageTest {

    @Test
    void 수신자가_null이면_생성할_수_없다() {
        // 발송 단계까지 가서 실패하지 않도록 생성 시점에 바로 막아야 한다.
        assertThatThrownBy(() -> new MailMessage(null, MailTemplateType.MEMBER_JOIN, Map.of()))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    void 템플릿이_null이면_생성할_수_없다() {
        assertThatThrownBy(() -> new MailMessage("user@example.com", null, Map.of()))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    void 템플릿_변수가_null이면_생성할_수_없다() {
        assertThatThrownBy(() -> new MailMessage("user@example.com", MailTemplateType.MEMBER_JOIN, null))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    void 넘긴_변수_Map이_나중에_바뀌어도_메시지_내용은_바뀌지_않는다() {
        // 발송 전에 호출부가 Map 을 재사용·수정해도 이미 만든 메시지의 수신 문구가 달라지면 안 된다.
        Map<String, String> variables = new HashMap<>();
        variables.put(MailTemplateType.LOGIN_ID, "user123");
        MailMessage message = new MailMessage("user@example.com", MailTemplateType.MEMBER_JOIN, variables);

        variables.put(MailTemplateType.LOGIN_ID, "changed");

        assertThat(message.variables()).containsEntry(MailTemplateType.LOGIN_ID, "user123");
    }

    @Test
    void 마스킹하면_로컬_파트의_첫_글자와_도메인만_남는다() {
        MailMessage message = message("user@example.com");

        assertThat(message.maskedTo()).isEqualTo("u***@example.com");
    }

    @Test
    void 한_글자_로컬_파트도_첫_글자와_도메인만_남는다() {
        // 로컬 파트가 한 글자면 결과적으로 로컬 파트 전체가 보이지만, 의도된 형식(첫 글자 + *** + @도메인)을 따르는지 확인한다.
        MailMessage message = message("a@b.com");

        assertThat(message.maskedTo()).isEqualTo("a***@b.com");
    }

    @ParameterizedTest
    @CsvSource({"invalid", "@example.com"})
    void 골뱅이가_없거나_맨_앞이면_전부_가린다(String to) {
        // 형식이 이상한 주소는 어느 부분이 개인정보인지 판단할 수 없으므로 일부라도 노출하면 안 된다.
        MailMessage message = message(to);

        assertThat(message.maskedTo()).isEqualTo("***");
    }

    @Test
    void 빈_문자열_주소도_전부_가린다() {
        // null 이 아니므로 생성은 되지만(공백 검사는 호출부 책임), 마스킹 중 예외 없이 "***"이어야 한다.
        MailMessage message = message("");

        assertThat(message.maskedTo()).isEqualTo("***");
    }

    @Test
    void 기록용_JSON에는_가린_주소와_변수_키만_담긴다() {
        // toString() 처럼 원문 주소·loginId 가 남으면 operation_log 에 개인정보가 쌓인다.
        MailMessage message = new MailMessage("user@example.com", MailTemplateType.MEMBER_JOIN,
                Map.of(MailTemplateType.LOGIN_ID, "user123"));

        assertThat(message.toLogDetail())
                .isEqualTo("{\"to\":\"u***@example.com\",\"variableKeys\":[\"loginId\"]}")
                .doesNotContain("user@example.com")
                .doesNotContain("user123");
    }

    @Test
    void 기록용_JSON의_변수_키는_정렬되어_항상_같은_문자열이_된다() {
        // Map 순서에 따라 결과가 바뀌면 같은 메일의 기록을 비교·검색하기 어렵다.
        MailMessage message = new MailMessage("user@example.com", MailTemplateType.MEMBER_JOIN,
                Map.of("zeta", "1", "alpha", "2", MailTemplateType.LOGIN_ID, "user123"));

        assertThat(message.toLogDetail())
                .isEqualTo("{\"to\":\"u***@example.com\",\"variableKeys\":[\"alpha\",\"loginId\",\"zeta\"]}");
    }

    @Test
    void 변수가_없으면_빈_배열로_기록된다() {
        MailMessage message = new MailMessage("user@example.com", MailTemplateType.MEMBER_WITHDRAW, Map.of());

        assertThat(message.toLogDetail()).isEqualTo("{\"to\":\"u***@example.com\",\"variableKeys\":[]}");
    }

    private MailMessage message(String to) {
        return new MailMessage(to, MailTemplateType.MEMBER_JOIN, Map.of(MailTemplateType.LOGIN_ID, "user123"));
    }
}
