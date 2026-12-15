package bkrc.chaptersofu.domain.log;

/**
 * 공통 로그 처리 결과.
 * 주의: DB 에 문자열로 저장되므로 이미 쓰인 값의 이름을 바꾸지 않는다.
 */
public enum LogStatus {
    /** 정상 처리됨(메일이면 발송 완료) */
    SUCCESS,
    /** 처리 중 예외 발생. message 에 사유가 남는다. */
    FAILED,
    /** 처리 대상이 아니어서 건너뜀(예: 수신 이메일 없음). message 에 사유가 남는다. */
    SKIPPED
}
