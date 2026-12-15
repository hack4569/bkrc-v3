package bkrc.chaptersofu.application.member.provided;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

@Schema(description = "회원 가입 요청")
public record MemberRegisterRequest(
        // 로그인 ID 는 영문·숫자·밑줄 4~20자로 제한한다. 이모지처럼 한 글자가 두 char 로 저장되는 문자가 들어오면
        // 메일 템플릿의 가리기(MailTemplate.mask)가 반쪽 문자를 남겨 문구가 깨지고, 로그·URL 등에서도 다루기 어렵기 때문이다.
        // 주의: 이 검증은 신규 가입에만 적용된다. 규칙 추가 전에 가입한 회원의 loginId 는 그대로 남아 있을 수 있다.
        @Schema(description = "로그인 ID (영문·숫자·밑줄 4~20자)", example = "user123")
        @NotBlank
        @Pattern(regexp = "^[a-zA-Z0-9_]{4,20}$", message = "로그인 ID는 영문, 숫자, 밑줄(_)로 4자 이상 20자 이하여야 합니다")
        String loginId,
        // 가입 환영 메일 등 알림 발송에 쓰인다. 선택 입력이며, 입력하지 않으면(null·빈 값) 알림 메일을 보내지 않는다.
        // 값을 넣었다면 형식과 길이(Member.email 컬럼 100자)를 검사한다. @Email·@Size 는 null 을 통과시키므로 선택값과 함께 쓸 수 있다.
        // 주의: @Email 은 형식만 확인하고 실제 수신 가능 여부는 보장하지 않는다(필요하면 이메일 인증 기능을 별도로 둔다).
        @Schema(description = "이메일 (선택)", example = "user@example.com", requiredMode = Schema.RequiredMode.NOT_REQUIRED)
        @Email(message = "이메일 형식이 올바르지 않습니다")
        @Size(max = 100, message = "이메일은 100자 이하여야 합니다")
        String email,
        @Schema(description = "비밀번호", example = "pass1234!")
        @NotBlank
        @Size(min = 8, max = 20, message = "비밀번호는 8자 이상 20자 이하여야 합니다")
        String password,
        @Schema(description = "비밀번호 확인", example = "pass1234!") @NotBlank String passwordCheck) {
}
