package bkrc.chaptersofu.application.coupon.required;

/**
 * 쿠폰 발급 요청을 비동기 처리 파이프라인(현재 Kafka)으로 보내는 출력 포트.
 * <p>application 계층이 adapter(Kafka 구현)에 직접 의존하지 않도록 의존 방향을 뒤집기 위해 둔다.
 */
public interface IssuanceRequestPublisher {

    /**
     * 결과를 기다리지 않고 발행한다. 다운로드 응답 지연을 막기 위한 경로이며, 발행 실패는 호출자에게 전달되지 않는다.
     */
    void publish(IssuanceRequested event);

    /**
     * 브로커 확인(ack)까지 기다린다. DLT 재처리처럼 성공 여부를 집계해야 하는 경로에서 사용한다.
     * 실패 시 IllegalStateException 을 던진다.
     */
    void publishAndWait(IssuanceRequested event);
}
