package bkrc.chaptersofu.adapter.client.slack;

import bkrc.chaptersofu.application.required.notification.BatchJobReport;
import bkrc.chaptersofu.application.required.notification.BatchJobReport.StepReport;
import bkrc.chaptersofu.application.required.notification.BatchNotifier;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestClient;

import java.time.Duration;
import java.time.format.DateTimeFormatter;
import java.util.Map;

/**
 * 배치 실행 결과를 Slack Incoming Webhook 으로 보내는 BatchNotifier 구현체.
 *
 * <p>웹훅 URL 이 비어 있으면(로컬·테스트 환경) 전송하지 않고 로그만 남긴다.
 * 그래서 웹훅을 설정하지 않은 환경에서도 배치와 애플리케이션이 정상 기동한다.
 *
 * <p>주의:
 * <ul>
 *   <li>웹훅 URL 경로 자체가 비밀값이므로 경로를 로그에 남기는 ExternalApiLoggingInterceptor 를 붙이지 않는다.
 *       실패 로그에도 URL 을 넣지 않는다.</li>
 *   <li>알림이 배치 종료를 오래 붙잡지 않도록 타임아웃을 짧게 둔다.</li>
 * </ul>
 */
@Slf4j
@Component
public class SlackBatchNotifier implements BatchNotifier {

    private static final DateTimeFormatter TIME_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final String webhookUrl;
    private final RestClient restClient;

    @Autowired
    public SlackBatchNotifier(
            RestClient.Builder restClientBuilder,
            @Value("${slack.batch-webhook-url:}") String webhookUrl,
            @Value("${external-api.slack.connect-timeout:2s}") Duration connectTimeout,
            @Value("${external-api.slack.read-timeout:5s}") Duration readTimeout
    ) {
        this.webhookUrl = webhookUrl;
        var requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(connectTimeout);
        requestFactory.setReadTimeout(readTimeout);
        // Spring Boot 가 주는 Builder 는 프로토타입이라 다른 클라이언트 설정과 섞이지 않는다.
        this.restClient = restClientBuilder
                .requestFactory(requestFactory)
                .build();
    }

    /**
     * HTTP 요청을 실제 네트워크와 분리해 검증할 수 있도록 구성된 RestClient 를 받는다(Yes24Client 와 같은 패턴).
     * 운영 환경에서는 @Autowired 가 지정된 생성자만 사용하므로 빈 생성자 선택 충돌이 발생하지 않는다.
     */
    SlackBatchNotifier(RestClient restClient, String webhookUrl) {
        this.restClient = restClient;
        this.webhookUrl = webhookUrl;
    }

    @Override
    public void send(BatchJobReport report) {
        if (!StringUtils.hasText(webhookUrl)) {
            // 웹훅이 없는 환경에서는 알림 대신 같은 내용을 로그로 남겨 결과를 확인할 수 있게 한다.
            log.info("[Batch] Slack 웹훅 URL 미설정으로 알림 생략\n{}", format(report));
            return;
        }

        // Slack Incoming Webhook 은 {"text": "..."} 형식의 JSON 만 보내면 되므로 별도 DTO 없이 Map 을 사용한다.
        restClient.post()
                .uri(webhookUrl)
                .contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("text", format(report)))
                .retrieve()
                .toBodilessEntity();
        log.info("[Batch] Slack 알림 전송 완료 job={}, status={}", report.jobName(), report.status());
    }

    /**
     * Slack mrkdwn 형식의 알림 본문을 만든다.
     * 첫 줄에 성공/실패와 핵심 합계를 두어 알림 미리보기만으로도 결과를 알 수 있게 하고, 아래에 Step 별 상세를 붙인다.
     * 테스트에서 전송 없이 본문을 검증할 수 있도록 package-private 으로 둔다.
     */
    static String format(BatchJobReport report) {
        StringBuilder sb = new StringBuilder();
        String icon = report.isSuccess() ? ":white_check_mark:" : ":x:";
        sb.append(icon).append(" *[배치] ").append(report.jobName()).append("* ").append(report.status()).append('\n');
        sb.append("저장 ").append(report.totalWriteCount())
                .append("건 · 읽기 ").append(report.totalReadCount())
                .append("건 · 필터 ").append(report.totalFilterCount())
                .append("건 · 스킵 ").append(report.totalSkipCount()).append("건\n");
        sb.append("실행 시간 ").append(formatDuration(report.duration()));
        if (report.startTime() != null) {
            sb.append(" (").append(TIME_FORMAT.format(report.startTime())).append(" 시작)");
        }
        sb.append('\n');

        for (StepReport step : report.steps()) {
            sb.append("\n• *").append(step.stepName()).append("* ").append(step.status()).append('\n');
            sb.append("  읽기 ").append(step.readCount())
                    .append(" / 필터 ").append(step.filterCount())
                    .append(" / 저장 ").append(step.writeCount()).append('\n');
            sb.append("  스킵 읽기 ").append(step.readSkipCount())
                    .append(" / 가공 ").append(step.processSkipCount())
                    .append(" / 저장 ").append(step.writeSkipCount()).append('\n');
            sb.append("  커밋 ").append(step.commitCount())
                    .append(" / 롤백 ").append(step.rollbackCount()).append('\n');
        }

        if (!report.failureMessages().isEmpty()) {
            sb.append("\n*실패 원인*\n");
            report.failureMessages().forEach(message -> sb.append("> ").append(message).append('\n'));
        }
        return sb.toString();
    }

    private static String formatDuration(Duration duration) {
        long seconds = duration.getSeconds();
        return String.format("%d분 %d초", seconds / 60, seconds % 60);
    }
}
