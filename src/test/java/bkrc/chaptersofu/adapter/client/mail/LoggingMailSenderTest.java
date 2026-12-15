package bkrc.chaptersofu.adapter.client.mail;

import bkrc.chaptersofu.application.required.email.MailMessage;
import bkrc.chaptersofu.application.required.email.MailSender;
import bkrc.chaptersofu.application.required.email.MailTemplateType;
import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.slf4j.LoggerFactory;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * LoggingMailSender 단위 테스트.
 *
 * <p>검증: MailTemplate 으로 만든 제목·본문이 INFO 로그에 남는지, 원래 이메일 주소·로그인 ID 가 로그에 남지 않는지,
 * 템플릿 변수 누락 시 "발송됨" 로그 없이 실패하는지, app.mail.sender 프로퍼티에 따른 빈 등록 조건.
 * <p>범위 밖: 템플릿 문구·마스킹 규칙의 세부 경계값(MailTemplateTest 에서 검증), 실제 발송(구현 없음), 중복 발송 방지.
 *
 * <p>주의: 테스트마다 로거 레벨을 INFO 로 고정하고 원래 레벨을 복원해 다른 테스트에 영향을 주지 않게 한다.
 */
@ExtendWith(OutputCaptureExtension.class)
class LoggingMailSenderTest {

    private static final String EMAIL = "secret.user@example.com";
    private static final String LOGIN_ID = "user123";

    // MailTemplate 은 상태가 없는 순수 문구 생성기이므로 mock 대신 실제 객체로 조합 결과까지 확인한다.
    private final LoggingMailSender sender = new LoggingMailSender(new MailTemplate());

    private Logger senderLogger;
    private Level previousLevel;

    @BeforeEach
    void setUp() {
        senderLogger = (Logger) LoggerFactory.getLogger(LoggingMailSender.class);
        previousLevel = senderLogger.getLevel();
        senderLogger.setLevel(Level.INFO);
    }

    @AfterEach
    void restoreLogLevel() {
        senderLogger.setLevel(previousLevel);
    }

    @Test
    void 템플릿으로_만든_제목과_본문을_INFO_로그로_남긴다(CapturedOutput output) {
        sender.send(joinMessage(LOGIN_ID));

        assertThat(output.getOut())
                .contains("MAIL_SENT(logging)")
                .contains("to=s***@example.com")
                .contains("subject=회원가입을 축하드립니다")
                .contains("u*****3님 회원가입을 진심으로 축하드립니다.");
    }

    @Test
    void 로그에_원래_이메일_주소와_로그인_ID가_남지_않는다(CapturedOutput output) {
        // 본문도 INFO 로 남기 때문에, 템플릿이 로그인 ID 를 가리지 않으면 운영 로그에 그대로 쌓인다.
        sender.send(joinMessage(LOGIN_ID));

        assertThat(output.getOut())
                .doesNotContain(EMAIL)
                .doesNotContain(LOGIN_ID);
    }

    @Test
    void 템플릿_변수가_없으면_발송_로그_없이_실패한다(CapturedOutput output) {
        // 잘못된 문구("null님")가 발송된 것처럼 기록되면 안 된다.
        MailMessage noLoginId = new MailMessage(EMAIL, MailTemplateType.MEMBER_JOIN, Map.of());

        assertThatThrownBy(() -> sender.send(noLoginId)).isInstanceOf(IllegalArgumentException.class);
        assertThat(output.getOut()).doesNotContain("MAIL_SENT(logging)");
    }

    @Test
    void 프로퍼티가_없으면_로깅_구현이_등록된다() {
        // 기본값(matchIfMissing=true)으로 실제 발송 없이 동작해야 개발 중 실제 메일이 나가는 사고를 막는다.
        contextRunner()
                .run(context -> assertThat(context).hasSingleBean(MailSender.class));
    }

    @Test
    void 프로퍼티가_logging이면_로깅_구현이_등록된다() {
        contextRunner()
                .withPropertyValues("app.mail.sender=logging")
                .run(context -> assertThat(context).hasSingleBean(LoggingMailSender.class));
    }

    @Test
    void 프로퍼티가_다른_값이면_로깅_구현이_등록되지_않는다() {
        // 다른 발송 구현을 고르면 두 구현이 동시에 빈으로 등록되지 않아야 한다.
        contextRunner()
                .withPropertyValues("app.mail.sender=smtp")
                .run(context -> assertThat(context).doesNotHaveBean(LoggingMailSender.class));
    }

    // LoggingMailSender 는 MailTemplate 빈에 의존하므로 함께 등록해야 컨텍스트가 뜬다.
    private ApplicationContextRunner contextRunner() {
        return new ApplicationContextRunner()
                .withUserConfiguration(MailTemplate.class, LoggingMailSender.class);
    }

    private MailMessage joinMessage(String loginId) {
        return new MailMessage(EMAIL, MailTemplateType.MEMBER_JOIN, Map.of(MailTemplateType.LOGIN_ID, loginId));
    }
}
