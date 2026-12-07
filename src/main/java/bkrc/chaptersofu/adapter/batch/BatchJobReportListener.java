package bkrc.chaptersofu.adapter.batch;

import bkrc.chaptersofu.application.required.notification.BatchJobReport;
import bkrc.chaptersofu.application.required.notification.BatchJobReport.StepReport;
import bkrc.chaptersofu.application.required.notification.BatchNotifier;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.batch.core.JobExecution;
import org.springframework.batch.core.JobExecutionListener;
import org.springframework.batch.core.StepExecution;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Job 이 끝나면 Step 별 건수(읽기·필터·저장·스킵·커밋·롤백)와 실행 시간, 실패 원인을 모아 BatchNotifier 로 한 번 알린다.
 *
 * <p>건수는 Spring Batch 가 StepExecution 에 이미 세어 두므로 직접 세지 않고 그대로 읽는다.
 * 그래서 StepExecutionListener 없이 JobExecutionListener 하나로 모든 Step 의 결과를 모을 수 있다.
 *
 * <p>주의:
 * <ul>
 *   <li>afterJob 은 Job 이 실패해도 호출되므로 성공·실패 알림을 모두 이곳에서 보낸다.
 *       단, 서버가 강제 종료되면 호출되지 않으므로 "알림이 오지 않음" 자체를 이상 신호로 봐야 한다.</li>
 *   <li>알림 전송 예외를 잡지 않으면 이미 끝난 배치가 실패로 기록될 수 있으므로 로그만 남기고 삼킨다.</li>
 *   <li>예외 메시지에는 외부 API URL 의 쿼리 문자열(알라딘 ttbkey 등)이 섞일 수 있어, Slack 으로 보내기 전에 제거한다.</li>
 * </ul>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class BatchJobReportListener implements JobExecutionListener {

    // 알림이 너무 길어지지 않도록 실패 원인은 최대 3개, 각 200자까지만 보낸다. 전체 스택은 애플리케이션 로그에서 확인한다.
    static final int MAX_FAILURE_MESSAGES = 3;
    static final int MAX_FAILURE_MESSAGE_LENGTH = 200;

    // URL 뒤의 쿼리 문자열(?key=value...)을 찾는다. 공백이나 따옴표가 나오기 전까지를 쿼리로 본다.
    private static final Pattern QUERY_STRING = Pattern.compile("\\?[^\\s\"']*");

    private final BatchNotifier batchNotifier;

    @Override
    public void afterJob(JobExecution jobExecution) {
        try {
            batchNotifier.send(toReport(jobExecution));
        } catch (Exception e) {
            // 알림 실패는 배치 결과와 무관하므로 Job 상태를 바꾸지 않는다. 대신 경고 로그로 남겨 추적할 수 있게 한다.
            log.warn("[Batch] 배치 결과 알림 전송 실패 job={}", jobExecution.getJobInstance().getJobName(), e);
        }
    }

    /**
     * Spring Batch 실행 결과를 알림용 값 객체로 변환한다. 테스트에서 직접 검증할 수 있도록 package-private 으로 둔다.
     */
    BatchJobReport toReport(JobExecution jobExecution) {
        List<StepReport> steps = jobExecution.getStepExecutions().stream()
                // getStepExecutions() 는 순서를 보장하지 않으므로 ID(생성 순서)로 정렬해 실행 순서대로 보여 준다.
                .sorted(Comparator.comparing(StepExecution::getId, Comparator.nullsLast(Comparator.naturalOrder())))
                .map(this::toStepReport)
                .toList();

        List<String> failureMessages = jobExecution.getAllFailureExceptions().stream()
                .limit(MAX_FAILURE_MESSAGES)
                .map(BatchJobReportListener::summarize)
                .toList();

        // afterJob 시점에 종료 시각이 아직 없을 수 있어, 없으면 현재 시각으로 실행 시간을 계산한다.
        LocalDateTime endTime = jobExecution.getEndTime() != null ? jobExecution.getEndTime() : LocalDateTime.now();

        return new BatchJobReport(
                jobExecution.getJobInstance().getJobName(),
                jobExecution.getStatus().name(),
                jobExecution.getStartTime(),
                endTime,
                steps,
                failureMessages
        );
    }

    private StepReport toStepReport(StepExecution step) {
        return new StepReport(
                step.getStepName(),
                step.getStatus().name(),
                step.getReadCount(),
                step.getFilterCount(),
                step.getWriteCount(),
                step.getReadSkipCount(),
                step.getProcessSkipCount(),
                step.getWriteSkipCount(),
                step.getCommitCount(),
                step.getRollbackCount()
        );
    }

    /**
     * 예외를 "예외클래스: 메시지" 한 줄로 요약한다. 쿼리 문자열을 지우고 길이를 제한해 비밀값 노출과 알림 폭주를 막는다.
     */
    static String summarize(Throwable throwable) {
        String message = throwable.getMessage() == null ? "" : throwable.getMessage();
        message = QUERY_STRING.matcher(message).replaceAll("?(생략)").replaceAll("\\s+", " ").trim();
        String summary = throwable.getClass().getSimpleName() + (message.isEmpty() ? "" : ": " + message);
        if (summary.length() > MAX_FAILURE_MESSAGE_LENGTH) {
            summary = summary.substring(0, MAX_FAILURE_MESSAGE_LENGTH) + "...";
        }
        return summary;
    }
}
