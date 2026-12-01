/**
 * 쿠폰 application 계층이 외부에 요구하는 출력 포트(저장소, 메시지 발행) 모음.
 * <p>주의: IssuanceRequested 는 Kafka __TypeId__ 헤더에 FQCN 으로 기록되므로 이 패키지에서 옮기면
 * 이미 발행된 메시지와 DLT 재처리 역직렬화가 깨질 수 있다.
 */
package bkrc.chaptersofu.application.coupon.required;
