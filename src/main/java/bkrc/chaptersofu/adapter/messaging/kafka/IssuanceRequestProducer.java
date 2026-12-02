package bkrc.chaptersofu.adapter.messaging.kafka;

import bkrc.chaptersofu.application.coupon.required.IssuanceRequested;
import bkrc.chaptersofu.application.coupon.required.IssuanceRequestPublisher;

import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;

import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

@Component
// IssuanceRequestPublisher 포트의 Kafka 구현체. 메시지 키를 userId 로 두어 같은 사용자의 요청이 같은 파티션에서 순서대로 처리되게 한다.
public class IssuanceRequestProducer implements IssuanceRequestPublisher {

    private final KafkaTemplate<String, Object> kafkaTemplate;

    public IssuanceRequestProducer(KafkaTemplate<String, Object> kafkaTemplate) {
        this.kafkaTemplate = kafkaTemplate;
    }

    @Override
    public void publish(IssuanceRequested event) {
        kafkaTemplate.send(IssuanceTopics.REQUESTED, String.valueOf(event.getUserId()), event);
    }

    @Override
    public void publishAndWait(IssuanceRequested event) {
        try {
            kafkaTemplate.send(IssuanceTopics.REQUESTED, String.valueOf(event.getUserId()), event)
                    .get(10, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        } catch (ExecutionException | TimeoutException e) {
            throw new IllegalStateException(e);
        }
    }
}
