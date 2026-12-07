package bkrc.chaptersofu.application.required.notification;

/**
 * 배치 실행 결과를 운영자에게 알리는 출력 포트.
 *
 * <p>헥사고날 구조에 따라 "무엇을 알릴지"는 이 포트로 정의하고, "어디로 보낼지"(Slack 웹훅 등)는 adapter 가 구현한다.
 * 주의: 구현체는 알림 실패를 예외로 던질 수 있으므로, 호출하는 쪽(Job 리스너)이 반드시 예외를 잡아
 * 알림 실패가 배치 결과에 영향을 주지 않게 해야 한다.
 */
public interface BatchNotifier {

    void send(BatchJobReport report);
}
