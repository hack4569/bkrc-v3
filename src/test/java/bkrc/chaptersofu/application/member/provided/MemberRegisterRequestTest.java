package bkrc.chaptersofu.application.member.provided;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 회원가입 요청의 loginId 형식 검증(영문·숫자·밑줄 4~20자)과 이메일 선택 입력 검증을 확인한다.
 *
 * <p>이 규칙은 이모지 등 서로게이트 쌍 문자가 loginId 에 들어와 메일 템플릿의 가리기 결과가 깨지는 문제를 막기 위해 추가했다.
 * 범위 밖: 컨트롤러에서 @Valid 가 실제로 적용되어 400 으로 응답하는지(MemberApi 통합 경로)는 검증하지 않는다.
 */
class MemberRegisterRequestTest {

    private static ValidatorFactory factory;
    private static Validator validator;

    @BeforeAll
    static void setUp() {
        factory = Validation.buildDefaultValidatorFactory();
        validator = factory.getValidator();
    }

    @AfterAll
    static void tearDown() {
        factory.close();
    }

    @ParameterizedTest
    @ValueSource(strings = {"user", "user123", "user_name", "USER_01", "abcdefghij0123456789"})
    void 영문_숫자_밑줄_4자에서_20자까지는_허용한다(String loginId) {
        assertThat(loginIdViolations(loginId)).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "abc",                    // 4자 미만
            "abcdefghij01234567890",  // 20자 초과
            "user-name",              // 하이픈
            "user name",              // 공백
            "user@123",               // 특수문자
            "이영학user",              // 한글
            "user😀"                  // 이모지(서로게이트 쌍) — 이 규칙을 추가한 직접적인 이유
    })
    void 형식에_맞지_않는_로그인_ID는_거부한다(String loginId) {
        assertThat(loginIdViolations(loginId)).isNotEmpty();
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", "user@example.com"})
    void 이메일은_입력하지_않아도_되고_입력하면_형식을_통과해야_한다(String email) {
        // 이메일은 선택값이다. 빈 값은 서비스에서 null 로 정규화되어 메일 발송을 건너뛴다.
        assertThat(emailViolations(email)).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"not-an-email", "user@", "   "})
    void 이메일을_입력했다면_형식이_올바라야_한다(String email) {
        // 선택값이라도 잘못된 주소가 저장되면 알림 메일이 계속 실패하므로 형식은 검사한다.
        assertThat(emailViolations(email)).isNotEmpty();
    }

    @org.junit.jupiter.api.Test
    void 이메일이_100자를_넘으면_거부한다() {
        // Member.email 컬럼 길이(100)를 넘으면 저장 단계에서 실패하므로 요청 단계에서 막는다.
        String longEmail = "a".repeat(95) + "@ex.com";
        assertThat(emailViolations(longEmail)).isNotEmpty();
    }

    private Set<ConstraintViolation<MemberRegisterRequest>> emailViolations(String email) {
        MemberRegisterRequest request = new MemberRegisterRequest("user123", email, "password1", "password1");
        return validator.validateProperty(request, "email");
    }

    private Set<ConstraintViolation<MemberRegisterRequest>> loginIdViolations(String loginId) {
        // 다른 필드는 모두 유효하게 두고 loginId 위반만 본다.
        MemberRegisterRequest request = new MemberRegisterRequest(loginId, "user@test.com", "password1", "password1");
        return validator.validateProperty(request, "loginId");
    }
}
