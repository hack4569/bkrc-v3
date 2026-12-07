package bkrc.chaptersofu.adapter.batch;

import bkrc.chaptersofu.application.required.notification.BatchJobReport;
import bkrc.chaptersofu.application.required.notification.BatchJobReport.StepReport;
import bkrc.chaptersofu.application.required.notification.BatchNotifier;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.JobExecution;
import org.springframework.batch.core.JobInstance;
import org.springframework.batch.core.JobParameters;
import org.springframework.batch.core.StepExecution;

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

/**
 * BatchJobReportListener 가 Spring Batch 실행 결과를 알림용 리포트로 올바르게 옮기는지 검증한다.
 * 실제 Job 을 돌리지 않고 JobExecution/StepExecution 을 직접 만들어 건수를 채운다. 알림 채널은 Mockito 로 격리한다.
 */
class BatchJobReportListenerTest {

    private static final LocalDateTime START = LocalDateTime.of(2026, 12, 3, 3, 0);

    private BatchNotifier batchNotifier;
    private BatchJobReportListener listener;

    @BeforeEach
    void setUp() {
        batchNotifier = mock(BatchNotifier.class);
        listener = new BatchJobReportListener(batchNotifier);
    }

    @Test
    void Job이_끝나면_Step별_건수를_모아_한_번_알린다() {
        JobExecution jobExecution = jobExecution(BatchStatus.COMPLETED);
        StepExecution fetch = step(jobExecution, "booksFetchStep", 1L);
        fetch.setReadCount(100);
        fetch.setFilterCount(15);
        fetch.setWriteCount(80);
        fetch.setReadSkipCount(1);
        fetch.setProcessSkipCount(3);
        fetch.setWriteSkipCount(1);
        fetch.setCommitCount(2);
        fetch.setRollbackCount(1);
        StepExecution refresh = step(jobExecution, "refreshCacheStep", 2L);
        refresh.setCommitCount(1);

        listener.afterJob(jobExecution);

        ArgumentCaptor<BatchJobReport> captor = ArgumentCaptor.forClass(BatchJobReport.class);
        verify(batchNotifier).send(captor.capture());
        BatchJobReport report = captor.getValue();

        assertThat(report.jobName()).isEqualTo("bookRecommendJob");
        assertThat(report.status()).isEqualTo("COMPLETED");
        assertThat(report.duration().getSeconds()).isEqualTo(90);
        // StepExecution 의 모든 건수가 빠짐없이 옮겨졌는지 확인한다.
        assertThat(report.steps()).containsExactly(
                new StepReport("booksFetchStep", "COMPLETED", 100, 15, 80, 1, 3, 1, 2, 1),
                new StepReport("refreshCacheStep", "COMPLETED", 0, 0, 0, 0, 0, 0, 1, 0)
        );
        assertThat(report.totalWriteCount()).isEqualTo(80);
        assertThat(report.totalSkipCount()).isEqualTo(5);
        assertThat(report.failureMessages()).isEmpty();
    }

    @Test
    void Step은_실행_순서대로_정렬한다() {
        // getStepExecutions() 는 Set 기반이라 순서를 보장하지 않으므로, ID 순으로 정렬되는지 확인한다.
        JobExecution jobExecution = jobExecution(BatchStatus.COMPLETED);
        step(jobExecution, "refreshCacheStep", 2L);
        step(jobExecution, "booksFetchStep", 1L);

        BatchJobReport report = listener.toReport(jobExecution);

        assertThat(report.steps()).extracting(StepReport::stepName)
                .containsExactly("booksFetchStep", "refreshCacheStep");
    }

    @Test
    void 실패한_Job은_실패_원인을_함께_알린다() {
        JobExecution jobExecution = jobExecution(BatchStatus.FAILED);
        jobExecution.addFailureException(new IllegalStateException("알라딘 응답 없음"));

        BatchJobReport report = listener.toReport(jobExecution);

        assertThat(report.status()).isEqualTo("FAILED");
        assertThat(report.failureMessages()).containsExactly("IllegalStateException: 알라딘 응답 없음");
    }

    @Test
    void 실패_원인의_쿼리_문자열은_지워서_비밀값이_노출되지_않는다() {
        // RestClient 예외 메시지에는 요청 URL 이 그대로 들어가 알라딘 ttbkey 가 섞일 수 있다.
        RuntimeException exception = new RuntimeException(
                "I/O error on GET request for \"https://www.aladin.co.kr/ttb/api/ItemList.aspx?ttbkey=SECRET&start=3\"");

        String summary = BatchJobReportListener.summarize(exception);

        assertThat(summary).doesNotContain("SECRET");
        assertThat(summary).contains("ItemList.aspx?(생략)");
    }

    @Test
    void 실패_원인은_최대_개수와_길이를_넘지_않는다() {
        JobExecution jobExecution = jobExecution(BatchStatus.FAILED);
        for (int i = 0; i < 5; i++) {
            jobExecution.addFailureException(new RuntimeException("x".repeat(500)));
        }

        BatchJobReport report = listener.toReport(jobExecution);

        // Slack 알림이 지나치게 길어지지 않도록 개수와 길이를 제한한다.
        assertThat(report.failureMessages()).hasSize(BatchJobReportListener.MAX_FAILURE_MESSAGES);
        assertThat(report.failureMessages()).allSatisfy(message ->
                assertThat(message).hasSize(BatchJobReportListener.MAX_FAILURE_MESSAGE_LENGTH + "...".length()));
    }

    @Test
    void 알림_전송이_실패해도_예외를_던지지_않는다() {
        // 알림 실패가 Job 결과를 실패로 바꾸면 안 되므로 리스너가 예외를 삼켜야 한다.
        doThrow(new IllegalStateException("Slack 장애")).when(batchNotifier).send(any());

        assertThatCode(() -> listener.afterJob(jobExecution(BatchStatus.COMPLETED)))
                .doesNotThrowAnyException();
    }

    @Test
    void 종료_시각이_없으면_현재_시각으로_실행_시간을_계산한다() {
        JobExecution jobExecution = jobExecution(BatchStatus.COMPLETED);
        jobExecution.setEndTime(null);

        BatchJobReport report = listener.toReport(jobExecution);

        assertThat(report.endTime()).isNotNull();
        assertThat(report.duration()).isPositive();
    }

    private JobExecution jobExecution(BatchStatus status) {
        JobExecution jobExecution = new JobExecution(new JobInstance(1L, "bookRecommendJob"), new JobParameters());
        jobExecution.setStatus(status);
        jobExecution.setStartTime(START);
        jobExecution.setEndTime(START.plusSeconds(90));
        return jobExecution;
    }

    private StepExecution step(JobExecution jobExecution, String name, Long id) {
        StepExecution step = jobExecution.createStepExecution(name);
        step.setId(id);
        step.setStatus(BatchStatus.COMPLETED);
        return step;
    }
}
