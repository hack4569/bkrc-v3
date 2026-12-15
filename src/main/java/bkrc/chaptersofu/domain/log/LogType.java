package bkrc.chaptersofu.domain.log;

/**
 * 공통 로그(operation_log)에 쌓이는 데이터 종류.
 *
 * <p>한 테이블에 여러 종류의 기록을 모으므로, 조회할 때 이 값으로 먼저 구분한다(인덱스 선두 컬럼).
 * 새 종류를 추가할 때는 값만 늘리면 된다. 주의: DB 에 문자열로 저장되므로 이미 쓰인 값의 이름을 바꾸면 기존 기록과 어긋난다.
 */
public enum LogType {
    /** 메일 발송 결과 */
    MAIL
}
