package bkrc.chaptersofu.application.log;

import bkrc.chaptersofu.domain.log.LogType;
import bkrc.chaptersofu.domain.log.OperationLog;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDateTime;
import java.util.regex.Pattern;

/**
 * 공통 로그(operation_log)를 기록하는 단일 진입점. 메일 외 다른 종류도 이 서비스로 기록한다.
 *
 * <p>설계 이유
 * <ul>
 *   <li><b>독립 트랜잭션(REQUIRES_NEW)</b>: 호출한 쪽 트랜잭션이 롤백돼도 "실패했다"는 기록은 남아야 한다.</li>
 *   <li><b>기록 실패는 삼킨다</b>: 로그 저장이 실패했다고 본 작업(메일 발송)을 실패로 만들면, 메시지가 재전달되어
 *       이미 나간 메일이 다시 발송된다. 그래서 기록 실패는 WARN 로그만 남기고 호출자에게 예외를 던지지 않는다.</li>
 *   <li>@Transactional 대신 TransactionTemplate 을 쓰는 이유: 커밋 시점 예외(제약 위반 등)는 프록시 밖에서 나므로
 *       메서드 안의 try-catch 로 잡을 수 없다. 템플릿을 try 로 감싸면 커밋 실패까지 이 클래스 안에서 처리된다.</li>
 * </ul>
 *
 * <p>주의: 본 작업은 성공했는데 기록 직전에 장애가 나면 기록이 빠질 수 있다. 그 경우는 WARN 로그로만 추적된다.
 */
@Slf4j
@Service
public class OperationLogRecorder {

    // 실패 사유(예외 메시지)에 섞여 들어온 이메일 주소를 찾는 패턴. 첫 글자와 도메인만 남기고 가린다(u***@example.com).
    // 이유: 실제 발송 구현(SMTP 등)의 예외 메시지에는 "550 <user@example.com> rejected"처럼 수신 주소 원문이 들어올 수 있어,
    //       그대로 저장하면 operation_log 에 개인정보가 영구히 남는다.
    private static final Pattern EMAIL = Pattern.compile("([A-Za-z0-9._%+-])[A-Za-z0-9._%+-]*(@[A-Za-z0-9.-]+)");

    private final OperationLogRepository operationLogRepository;
    private final TransactionTemplate requiresNew;

    public OperationLogRecorder(OperationLogRepository operationLogRepository,
                                PlatformTransactionManager transactionManager) {
        this.operationLogRepository = operationLogRepository;
        this.requiresNew = new TransactionTemplate(transactionManager);
        this.requiresNew.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    public void success(LogType logType, String action, String detail) {
        save(OperationLog.success(logType, action, detail, LocalDateTime.now()));
    }

    public void failed(LogType logType, String action, String detail, Throwable cause) {
        save(OperationLog.failed(logType, action, detail, reason(cause), LocalDateTime.now()));
    }

    public void skipped(LogType logType, String action, String detail, String reason) {
        save(OperationLog.skipped(logType, action, detail, reason, LocalDateTime.now()));
    }

    // 실패 사유 문자열을 만든다.
    // - cause 가 null 이어도 기록 자체는 남겨야 하므로 예외를 던지지 않는다(이 클래스는 호출자에게 예외를 전파하지 않는 것이 원칙).
    // - 예외 메시지가 없으면 예외 이름이라도 남겨야 원인 분류가 가능하다.
    // - 메시지에 섞인 이메일 주소는 가린다.
    static String reason(Throwable cause) {
        if (cause == null) {
            return "UNKNOWN";
        }
        String message = cause.getMessage();
        if (message == null) {
            return cause.getClass().getSimpleName();
        }
        return cause.getClass().getSimpleName() + ": " + EMAIL.matcher(message).replaceAll("$1***$2");
    }

    private void save(OperationLog operationLog) {
        try {
            requiresNew.executeWithoutResult(status -> operationLogRepository.save(operationLog));
        } catch (RuntimeException e) {
            log.warn("OPERATION_LOG_SAVE_FAILED type={} action={} status={} cause={}",
                    operationLog.getLogType(), operationLog.getAction(), operationLog.getStatus(), e.toString());
        }
    }
}
