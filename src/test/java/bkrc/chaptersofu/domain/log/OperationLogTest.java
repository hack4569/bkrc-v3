package bkrc.chaptersofu.domain.log;

import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * OperationLog 엔티티 순수 단위 테스트.
 *
 * <p>검증: 팩토리별 상태(SUCCESS/FAILED/SKIPPED)와 사유, 넘긴 값(createdAt 등)이 그대로 담기는지,
 * message 500자 경계(초과는 잘림, 정확히 500자·null 은 그대로).
 * <p>범위 밖: JPA 매핑·컬럼 길이 제약 실제 동작(OperationLogRecorderTest 에서 H2 로 저장 확인), 보관 기간 정책(미구현).
 */
class OperationLogTest {

    // 생성 시각은 호출부가 넘긴 값을 그대로 써야 하므로 고정 시각으로 확인한다.
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 15, 10, 0);

    @Test
    void success_는_SUCCESS_상태이고_사유가_없다() {
        OperationLog log = OperationLog.success(LogType.MAIL, "MEMBER_JOIN", "{}", NOW);

        assertThat(log.getStatus()).isEqualTo(LogStatus.SUCCESS);
        assertThat(log.getMessage()).isNull();
        assertThat(log.getLogType()).isEqualTo(LogType.MAIL);
        assertThat(log.getAction()).isEqualTo("MEMBER_JOIN");
        assertThat(log.getDetail()).isEqualTo("{}");
    }

    @Test
    void failed_는_FAILED_상태와_사유를_담는다() {
        OperationLog log = OperationLog.failed(LogType.MAIL, "MEMBER_JOIN", null, "IllegalStateException: down", NOW);

        assertThat(log.getStatus()).isEqualTo(LogStatus.FAILED);
        assertThat(log.getMessage()).isEqualTo("IllegalStateException: down");
    }

    @Test
    void skipped_는_SKIPPED_상태와_사유를_담는다() {
        OperationLog log = OperationLog.skipped(LogType.MAIL, "MEMBER_JOIN", null, "no-email", NOW);

        assertThat(log.getStatus()).isEqualTo(LogStatus.SKIPPED);
        assertThat(log.getMessage()).isEqualTo("no-email");
    }

    @Test
    void createdAt_은_넘긴_시각을_그대로_쓴다() {
        // 엔티티가 스스로 now() 를 쓰면 테스트·재처리 시 시각을 통제할 수 없다.
        OperationLog log = OperationLog.success(LogType.MAIL, "MEMBER_JOIN", null, NOW);

        assertThat(log.getCreatedAt()).isEqualTo(NOW);
    }

    @Test
    void 사유가_500자를_넘으면_500자로_잘린다() {
        // 긴 예외 메시지가 컬럼 길이를 넘으면 기록 자체가 실패하므로 저장 전에 잘라야 한다.
        String reason = "a".repeat(500) + "b";

        OperationLog log = OperationLog.failed(LogType.MAIL, "MEMBER_JOIN", null, reason, NOW);

        assertThat(log.getMessage()).hasSize(500).isEqualTo("a".repeat(500));
    }

    @Test
    void 사유가_정확히_500자면_그대로_둔다() {
        String reason = "a".repeat(499) + "z";

        OperationLog log = OperationLog.failed(LogType.MAIL, "MEMBER_JOIN", null, reason, NOW);

        assertThat(log.getMessage()).isEqualTo(reason);
    }

    @Test
    void 사유가_null_이면_null_로_둔다() {
        OperationLog log = OperationLog.skipped(LogType.MAIL, "MEMBER_JOIN", null, null, NOW);

        assertThat(log.getMessage()).isNull();
    }
}
