package bkrc.chaptersofu.adapter.messaging.kafka;

import bkrc.chaptersofu.application.coupon.required.IssuanceRequested;

import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

@Component
public class IssuanceWorker {

    private final IssuanceWriter issuanceWriter;

    public IssuanceWorker(IssuanceWriter issuanceWriter) {
        this.issuanceWriter = issuanceWriter;
    }

    // autoStartup 을 프로퍼티로 뺀 이유: KafkaConfig 가 리스너 컨테이너 팩토리를 직접 만들기 때문에
    // Spring Boot 의 spring.kafka.listener.auto-startup 설정이 적용되지 않는다. 기본값 true 라 운영 동작은 그대로이고,
    // 브로커가 없는 테스트 프로필에서만 false 로 꺼서 연결 재시도 로그/지연을 막는다.
    @KafkaListener(
            topics = IssuanceTopics.REQUESTED,
            groupId = IssuanceTopics.CONSUMER_GROUP,
            concurrency = "3",
            autoStartup = "${app.kafka.listener.auto-startup:true}"
    )
    public void consume(IssuanceRequested event) {
        issuanceWriter.write(event);
    }
}
