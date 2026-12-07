package bkrc.chaptersofu.application.required.notification;

import bkrc.chaptersofu.application.required.notification.BatchJobReport.StepReport;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 알림용 리포트의 합계·실행 시간·불변성 계산을 검증한다. 스프링 없는 순수 단위 테스트다.
 */
class BatchJobReportTest {

    private static final LocalDateTime START = LocalDateTime.of(2026, 12, 3, 3, 0);

    @Test
    void 여러_Step의_건수를_합산한다() {
        BatchJobReport report = new BatchJobReport("job", "COMPLETED", START, START.plusMinutes(1), List.of(
                new StepReport("a", "COMPLETED", 10, 2, 7, 1, 0, 0, 1, 0),
                new StepReport("b", "COMPLETED", 5, 1, 3, 0, 1, 1, 1, 1)
        ), List.of());

        assertThat(report.totalReadCount()).isEqualTo(15);
        assertThat(report.totalFilterCount()).isEqualTo(3);
        assertThat(report.totalWriteCount()).isEqualTo(10);
        assertThat(report.totalSkipCount()).isEqualTo(3);
        assertThat(report.isSuccess()).isTrue();
    }

    @Test
    void 시작_시각이_없으면_실행_시간은_0이다() {
        // Job 이 시작되기 전에 실패하면 startTime 이 null 일 수 있으므로 NPE 없이 0 으로 처리해야 한다.
        BatchJobReport report = new BatchJobReport("job", "FAILED", null, START, null, null);

        assertThat(report.duration()).isEqualTo(Duration.ZERO);
        assertThat(report.steps()).isEmpty();
        assertThat(report.failureMessages()).isEmpty();
        assertThat(report.isSuccess()).isFalse();
    }

    @Test
    void 생성_후_원본_리스트를_바꿔도_리포트는_바뀌지_않는다() {
        List<String> messages = new ArrayList<>(List.of("첫 번째 오류"));
        BatchJobReport report = new BatchJobReport("job", "FAILED", START, START, List.of(), messages);

        messages.add("나중에 추가된 오류");

        assertThat(report.failureMessages()).containsExactly("첫 번째 오류");
    }
}
