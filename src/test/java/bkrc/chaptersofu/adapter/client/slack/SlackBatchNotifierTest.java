package bkrc.chaptersofu.adapter.client.slack;

import bkrc.chaptersofu.application.required.notification.BatchJobReport;
import bkrc.chaptersofu.application.required.notification.BatchJobReport.StepReport;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.RestClient;

import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

/**
 * SlackBatchNotifier 가 Slack 웹훅 규격({"text": ...})으로 배치 결과를 보내는지 검증한다.
 * 실제 네트워크 대신 MockRestServiceServer 로 요청을 가로챈다(Yes24ClientTest 와 같은 패턴).
 */
class SlackBatchNotifierTest {

    private static final String WEBHOOK_URL = "https://hooks.slack.com/services/T000/B000/secret";
    private static final LocalDateTime START = LocalDateTime.of(2026, 12, 3, 3, 0, 0);

    @Test
    void 웹훅_URL로_text_필드를_담은_JSON을_POST한다() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        SlackBatchNotifier notifier = new SlackBatchNotifier(builder.build(), WEBHOOK_URL);

        // Slack Incoming Webhook 은 POST + JSON text 필드만 받으므로 그 규격을 지키는지 확인한다.
        server.expect(requestTo(WEBHOOK_URL))
                .andExpect(method(HttpMethod.POST))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("\"text\"")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("저장 80건")))
                .andRespond(withSuccess("ok", MediaType.TEXT_PLAIN));

        notifier.send(성공_리포트());

        server.verify();
    }

    @Test
    void 웹훅_URL이_없으면_요청을_보내지_않는다() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        SlackBatchNotifier notifier = new SlackBatchNotifier(builder.build(), "");

        // 로컬·테스트 환경처럼 웹훅이 없으면 예외 없이 건너뛰어야 배치가 영향을 받지 않는다.
        notifier.send(성공_리포트());

        // 기대한 요청이 하나도 없으므로, 요청이 나갔다면 verify 전에 MockRestServiceServer 가 실패시킨다.
        server.verify();
    }

    @Test
    void Slack이_오류를_응답하면_예외를_던진다() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        SlackBatchNotifier notifier = new SlackBatchNotifier(builder.build(), WEBHOOK_URL);
        server.expect(requestTo(WEBHOOK_URL)).andRespond(withStatus(HttpStatus.INTERNAL_SERVER_ERROR));

        // 예외 처리는 호출하는 Job 리스너의 책임이므로, 구현체는 실패를 숨기지 않고 그대로 알려야 한다.
        assertThatThrownBy(() -> notifier.send(성공_리포트()))
                .isInstanceOf(HttpServerErrorException.class);
    }

    @Test
    void 성공_알림_본문에_합계와_Step별_건수가_모두_담긴다() {
        String message = SlackBatchNotifier.format(성공_리포트());

        assertThat(message).startsWith(":white_check_mark: *[배치] bookRecommendJob* COMPLETED");
        assertThat(message).contains("저장 80건 · 읽기 100건 · 필터 15건 · 스킵 5건");
        assertThat(message).contains("실행 시간 2분 5초 (2026-12-03 03:00:00 시작)");
        assertThat(message).contains("• *booksFetchStep* COMPLETED");
        assertThat(message).contains("읽기 100 / 필터 15 / 저장 80");
        assertThat(message).contains("스킵 읽기 1 / 가공 3 / 저장 1");
        assertThat(message).contains("커밋 2 / 롤백 1");
        assertThat(message).contains("• *refreshCacheStep* COMPLETED");
        // 실패 원인이 없으면 실패 섹션을 만들지 않아 알림이 불필요하게 길어지지 않는다.
        assertThat(message).doesNotContain("실패 원인");
    }

    @Test
    void 실패_알림_본문에는_실패_표시와_원인이_담긴다() {
        BatchJobReport report = new BatchJobReport("bookRecommendJob", "FAILED", START, START.plusSeconds(3),
                List.of(), List.of("AladinClientException: 연결 시간 초과"));

        String message = SlackBatchNotifier.format(report);

        assertThat(message).startsWith(":x: *[배치] bookRecommendJob* FAILED");
        assertThat(message).contains("*실패 원인*");
        assertThat(message).contains("> AladinClientException: 연결 시간 초과");
    }

    private BatchJobReport 성공_리포트() {
        return new BatchJobReport("bookRecommendJob", "COMPLETED", START, START.plusSeconds(125),
                List.of(
                        new StepReport("booksFetchStep", "COMPLETED", 100, 15, 80, 1, 3, 1, 2, 1),
                        new StepReport("refreshCacheStep", "COMPLETED", 0, 0, 0, 0, 0, 0, 1, 0)
                ),
                List.of());
    }
}
