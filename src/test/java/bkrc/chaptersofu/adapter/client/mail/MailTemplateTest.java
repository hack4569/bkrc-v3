package bkrc.chaptersofu.adapter.client.mail;

import bkrc.chaptersofu.application.required.email.MailMessage;
import bkrc.chaptersofu.application.required.email.MailTemplateType;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * MailTemplate 단위 테스트.
 *
 * <p>검증: MEMBER_JOIN·MEMBER_MODIFY·MEMBER_WITHDRAW 제목·본문 문구(정확히 일치), 모든 템플릿 본문의 원래 로그인 ID 비노출, 로그인 ID 가리기 규칙(mask)의 길이별 경계값(1·2·3글자 이상),
 * 한글·영문·숫자 혼합 처리, 가운데 글자 비노출, 모든 템플릿에서 필수 변수(LOGIN_ID) 누락·빈 값 시 IllegalArgumentException.
 * <p>범위 밖: 로그 출력(LoggingMailSenderTest 담당), 변수 값이 null 인 경우(MailMessage 생성 시 Map.copyOf 에서
 * NPE 가 나서 이 클래스까지 오지 않음), 이모지 등 서로게이트 쌍 문자(정책 미정이라 단언하지 않음).
 *
 * <p>MailTemplate 은 상태·의존성이 없는 순수 문구 생성기라 스프링 없이 new 로 생성한다.
 */
class MailTemplateTest {

    private static final String EMAIL = "user@example.com";

    private final MailTemplate template = new MailTemplate();

    @Test
    void 회원가입_메일_제목은_고정_문구다() {
        MailTemplate.Rendered rendered = template.render(joinMessage("user123"));

        assertThat(rendered.subject()).isEqualTo("회원가입을 축하드립니다");
    }

    @Test
    void 회원가입_메일_본문은_가린_로그인_ID와_축하_문구로_만든다() {
        // 사용자 요구 형식("이*학님 ...")과 마침표까지 정확히 일치해야 한다.
        MailTemplate.Rendered rendered = template.render(joinMessage("user123"));

        assertThat(rendered.body()).isEqualTo("u*****3님 회원가입을 진심으로 축하드립니다.");
    }

    @Test
    void 회원가입_메일_본문에_원래_로그인_ID가_들어가지_않는다() {
        // 본문은 로그에도 남으므로 원래 값이 노출되면 개인정보가 운영 로그에 쌓인다.
        MailTemplate.Rendered rendered = template.render(joinMessage("user123"));

        assertThat(rendered.body()).doesNotContain("user123");
    }

    @ParameterizedTest
    @CsvSource({
            "이영학, 이*학",
            "user123, u*****3",
            "abc, a*c",
            "abcd, a**d"
    })
    void 세_글자_이상은_첫_글자와_마지막_글자만_남기고_가운데를_가린다(String value, String expected) {
        assertThat(MailTemplate.mask(value)).isEqualTo(expected);
    }

    @Test
    void 두_글자는_첫_글자만_남긴다() {
        // 마지막 글자까지 남기면 두 글자 모두 노출되므로 마지막 글자를 가려야 한다.
        assertThat(MailTemplate.mask("ab")).isEqualTo("a*");
    }

    @Test
    void 한_글자는_전부_가린다() {
        // 첫 글자를 남기면 원래 값 전체가 노출된다.
        assertThat(MailTemplate.mask("a")).isEqualTo("*");
    }

    @ParameterizedTest
    @CsvSource({
            "홍길동abc12, 홍******2",
            "a가1, a*1",
            "가1, 가*"
    })
    void 한글_영문_숫자가_섞여도_문자_수_기준으로_가린다(String value, String expected) {
        // 한글도 BMP 문자라 한 글자가 char 하나이므로 영문과 같은 길이 규칙을 따라야 한다.
        assertThat(MailTemplate.mask(value)).isEqualTo(expected);
    }

    @Test
    void 가린_결과에_원래_값의_가운데_글자가_남지_않는다() {
        // 가운데 글자가 하나라도 남으면 가리기 목적이 깨진다. 서로 다른 글자로 구성해 어느 글자가 남는지 확인한다.
        String value = "abcdefg";

        String masked = MailTemplate.mask(value);

        assertThat(masked).hasSize(value.length());
        for (char middle : "bcdef".toCharArray()) {
            assertThat(masked).doesNotContain(String.valueOf(middle));
        }
    }

    @Test
    void 로그인_ID_변수가_없으면_예외가_발생한다() {
        // "null님" 같은 잘못된 메일이 나가지 않도록 발송 전에 실패해야 한다.
        MailMessage message = new MailMessage(EMAIL, MailTemplateType.MEMBER_JOIN, Map.of());

        assertThatThrownBy(() -> template.render(message))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("template=" + MailTemplateType.MEMBER_JOIN)
                .hasMessageContaining("key=" + MailTemplateType.LOGIN_ID);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "  "})
    void 로그인_ID가_빈_값이거나_공백이면_예외가_발생한다(String blank) {
        // 빈 값이면 "님 회원가입을..." 처럼 이름 자리가 빈 메일이 나가므로 누락과 같게 취급해야 한다.
        MailMessage message = joinMessage(blank);

        assertThatThrownBy(() -> template.render(message))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("template=" + MailTemplateType.MEMBER_JOIN)
                .hasMessageContaining("key=" + MailTemplateType.LOGIN_ID);
    }

    @Test
    void 회원정보_변경_메일_제목은_고정_문구다() {
        MailTemplate.Rendered rendered = template.render(message(MailTemplateType.MEMBER_MODIFY, "user123"));

        assertThat(rendered.subject()).isEqualTo("회원정보가 변경되었습니다");
    }

    @Test
    void 회원정보_변경_메일_본문은_가린_로그인_ID와_본인_확인_안내_문구로_만든다() {
        // 보안 알림 성격이라 "본인이 변경하지 않았다면" 안내 문장까지 정확히 일치해야 한다.
        MailTemplate.Rendered rendered = template.render(message(MailTemplateType.MEMBER_MODIFY, "user123"));

        assertThat(rendered.body()).isEqualTo(
                "u*****3님 회원정보가 정상적으로 변경되었습니다. 본인이 변경하지 않았다면 고객센터로 문의해 주세요.");
    }

    @Test
    void 회원_탈퇴_메일_제목은_고정_문구다() {
        MailTemplate.Rendered rendered = template.render(message(MailTemplateType.MEMBER_WITHDRAW, "user123"));

        assertThat(rendered.subject()).isEqualTo("회원 탈퇴가 완료되었습니다");
    }

    @Test
    void 회원_탈퇴_메일_본문은_가린_로그인_ID와_감사_문구로_만든다() {
        MailTemplate.Rendered rendered = template.render(message(MailTemplateType.MEMBER_WITHDRAW, "user123"));

        assertThat(rendered.body()).isEqualTo(
                "u*****3님 회원 탈퇴가 정상적으로 처리되었습니다. 그동안 이용해 주셔서 감사합니다.");
    }

    @ParameterizedTest
    @EnumSource(MailTemplateType.class)
    void 모든_메일_본문에_원래_로그인_ID가_들어가지_않는다(MailTemplateType type) {
        // 템플릿이 추가될 때 mask 를 빠뜨리면 원래 로그인 ID 가 운영 로그에 남으므로 모든 종류를 함께 확인한다.
        MailTemplate.Rendered rendered = template.render(message(type, "user123"));

        assertThat(rendered.body()).doesNotContain("user123");
    }

    @ParameterizedTest
    @EnumSource(MailTemplateType.class)
    void 모든_메일은_로그인_ID_변수가_없으면_예외가_발생한다(MailTemplateType type) {
        // 수정·탈퇴 메일도 "null님" 같은 잘못된 메일이 나가지 않도록 발송 전에 실패해야 한다.
        MailMessage message = new MailMessage(EMAIL, type, Map.of());

        assertThatThrownBy(() -> template.render(message))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("template=" + type)
                .hasMessageContaining("key=" + MailTemplateType.LOGIN_ID);
    }

    @ParameterizedTest
    @EnumSource(MailTemplateType.class)
    void 모든_메일은_로그인_ID가_공백이면_예외가_발생한다(MailTemplateType type) {
        MailMessage message = message(type, "  ");

        assertThatThrownBy(() -> template.render(message))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("template=" + type);
    }

    private MailMessage joinMessage(String loginId) {
        return message(MailTemplateType.MEMBER_JOIN, loginId);
    }

    // 템플릿 종류만 바꿔 같은 로그인 ID 로 메시지를 만들기 위한 헬퍼.
    private MailMessage message(MailTemplateType type, String loginId) {
        return new MailMessage(EMAIL, type, Map.of(MailTemplateType.LOGIN_ID, loginId));
    }
}
