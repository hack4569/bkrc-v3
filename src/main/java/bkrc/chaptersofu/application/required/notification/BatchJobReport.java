package bkrc.chaptersofu.application.required.notification;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 배치 Job 1회 실행 결과를 알림용으로 요약한 값 객체.
 *
 * <p>application 계층이 Spring Batch 타입(JobExecution, StepExecution)에 직접 의존하지 않도록,
 * adapter 의 Job 리스너가 실행 결과를 이 record 로 변환해 BatchNotifier 포트에 넘긴다.
 * 그래서 알림 채널(Slack, 이메일 등)을 바꿔도 리스너와 건수 수집 로직은 바뀌지 않는다.
 *
 * @param jobName         Job 이름
 * @param status          최종 상태 문자열 (COMPLETED, FAILED 등)
 * @param startTime       시작 시각 (Job 이 시작되지 못했으면 null 일 수 있다)
 * @param endTime         종료 시각
 * @param steps           Step 별 건수 요약. 실행 순서대로 담는다.
 * @param failureMessages 실패 원인 요약. 비밀값이 섞이지 않도록 리스너에서 정제한 메시지만 담는다.
 */
public record BatchJobReport(
        String jobName,
        String status,
        LocalDateTime startTime,
        LocalDateTime endTime,
        List<StepReport> steps,
        List<String> failureMessages
) {

    public BatchJobReport {
        // 외부에서 넘긴 리스트가 나중에 바뀌어도 알림 내용이 흔들리지 않도록 불변 복사본으로 보관한다.
        steps = steps == null ? List.of() : List.copyOf(steps);
        failureMessages = failureMessages == null ? List.of() : List.copyOf(failureMessages);
    }

    public boolean isSuccess() {
        return "COMPLETED".equals(status);
    }

    /**
     * 실행 시간. 시작·종료 시각 중 하나라도 없으면(시작 전 실패 등) 0 으로 본다.
     */
    public Duration duration() {
        if (startTime == null || endTime == null) {
            return Duration.ZERO;
        }
        return Duration.between(startTime, endTime);
    }

    // 아래 합계는 알림 첫 줄에 핵심 수치를 보여 주기 위한 것이다. Tasklet Step 은 건수가 0 이라 합계에 영향이 없다.
    public long totalReadCount() {
        return steps.stream().mapToLong(StepReport::readCount).sum();
    }

    public long totalWriteCount() {
        return steps.stream().mapToLong(StepReport::writeCount).sum();
    }

    public long totalFilterCount() {
        return steps.stream().mapToLong(StepReport::filterCount).sum();
    }

    public long totalSkipCount() {
        return steps.stream().mapToLong(StepReport::skipCount).sum();
    }

    /**
     * Step 1회 실행의 건수 요약.
     *
     * @param readCount        Reader 가 읽은 건수
     * @param filterCount      Processor 가 null 을 반환해 걸러진 건수
     * @param writeCount       Writer 가 저장한 건수 (신규 INSERT 와 기존 UPDATE 합계)
     * @param readSkipCount    읽기 중 예외로 건너뛴 건수
     * @param processSkipCount 가공 중 예외로 건너뛴 건수
     * @param writeSkipCount   저장 중 예외로 건너뛴 건수
     * @param commitCount      커밋 횟수 (chunk 수에 가깝다)
     * @param rollbackCount    롤백 횟수. 0 이 아니면 skip 스캔이나 재시도가 일어났다는 뜻이다.
     */
    public record StepReport(
            String stepName,
            String status,
            long readCount,
            long filterCount,
            long writeCount,
            long readSkipCount,
            long processSkipCount,
            long writeSkipCount,
            long commitCount,
            long rollbackCount
    ) {
        public long skipCount() {
            return readSkipCount + processSkipCount + writeSkipCount;
        }
    }
}
