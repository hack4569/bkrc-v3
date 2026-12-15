package bkrc.chaptersofu.domain.log;

import jakarta.persistence.*;
import lombok.Getter;

import java.time.LocalDateTime;

/**
 * 여러 종류의 작업 결과(메일 발송 등)를 한 곳에 남기는 공통 로그.
 *
 * <p>목적: "회원가입 메일이 실제로 나갔는가"처럼 비동기 처리 결과를 DB 에서 확인하기 위함이다.
 * 종류(logType)마다 필요한 정보가 다르므로 공통 컬럼만 두고, 종류별 추가 정보는 detail(JSON 문자열)에 담는다.
 * 그래야 새 종류가 생겨도 컬럼을 추가하지 않아도 된다.
 *
 * <p>주의
 * <ul>
 *   <li>개인정보(이메일 주소 등)는 저장하지 않는다. 대상·업무 식별자 컬럼도 두지 않으므로 detail 에도 넣지 않는다.</li>
 *   <li>기록은 한 번 쓰면 바뀌지 않는 이력이므로 수정 메서드를 두지 않는다.</li>
 *   <li>계속 쌓이는 테이블이다. 보관 기간 정책(오래된 기록 삭제)은 아직 없다.</li>
 * </ul>
 */
@Entity
@Getter
@Table(
        name = "operation_log"
//        indexes = {
//                // 종류별 최근 기록 조회(예: 오늘 실패한 메일)
//                @Index(name = "idx_operation_log_type_created", columnList = "log_type, created_at")
//        }
)
public class OperationLog {

    // 사유가 길면(예외 메시지) 컬럼 길이를 넘어 기록 자체가 실패하므로 저장 전에 잘라낸다.
    static final int MESSAGE_MAX_LENGTH = 500;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long logId;

    @Enumerated(EnumType.STRING)
    @Column(name = "log_type", nullable = false, length = 30)
    private LogType logType;

    /** 세부 작업. 메일이면 템플릿 종류(MEMBER_JOIN 등) */
    @Column(nullable = false, length = 50)
    private String action;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private LogStatus status;

    /** 종류별 추가 정보(JSON 문자열). 없을 수 있다. */
    @Column(columnDefinition = "TEXT")
    private String detail;

    /** 실패·건너뜀 사유 */
    @Column(length = MESSAGE_MAX_LENGTH)
    private String message;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    protected OperationLog() {
    }

    private OperationLog(LogType logType, String action, LogStatus status,
                         String detail, String message, LocalDateTime createdAt) {
        this.logType = logType;
        this.action = action;
        this.status = status;
        this.detail = detail;
        this.message = truncate(message);
        this.createdAt = createdAt;
    }

    public static OperationLog success(LogType logType, String action, String detail, LocalDateTime now) {
        return new OperationLog(logType, action, LogStatus.SUCCESS, detail, null, now);
    }

    public static OperationLog failed(LogType logType, String action, String detail, String reason,
                                      LocalDateTime now) {
        return new OperationLog(logType, action, LogStatus.FAILED, detail, reason, now);
    }

    public static OperationLog skipped(LogType logType, String action, String detail, String reason,
                                       LocalDateTime now) {
        return new OperationLog(logType, action, LogStatus.SKIPPED, detail, reason, now);
    }

    private static String truncate(String value) {
        if (value == null || value.length() <= MESSAGE_MAX_LENGTH) {
            return value;
        }
        return value.substring(0, MESSAGE_MAX_LENGTH);
    }
}
