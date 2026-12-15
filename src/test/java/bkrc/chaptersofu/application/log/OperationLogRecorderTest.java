package bkrc.chaptersofu.application.log;

import bkrc.chaptersofu.adapter.webapi.CommonApiTest;
import bkrc.chaptersofu.domain.log.LogStatus;
import bkrc.chaptersofu.domain.log.LogType;
import bkrc.chaptersofu.domain.log.OperationLog;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionSystemException;
import org.springframework.transaction.support.SimpleTransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * OperationLogRecorder 통합 테스트(실제 H2).
 *
 * <p>검증: success/failed/skipped 저장과 종류별 최신순 조회(findTop100ByLogTypeOrderByLogIdDesc), failed 사유 형식("예외 단순명: 메시지"),
 * 바깥 트랜잭션이 롤백돼도 기록이 남는지(REQUIRES_NEW), 저장·커밋 실패를 삼키고 WARN 로그만 남기는지.
 * <p>범위 밖: 메일 발송 흐름(LoggingMailSenderTest 담당), MySQL 고유 동작(H2 MySQL 모드로만 확인),
 * 로그 보관 기간 정책(미구현).
 *
 * <p>주의
 * <ul>
 *   <li>클래스에 @Transactional 을 두지 않는다. 테스트 트랜잭션 안에서는 REQUIRES_NEW 의 독립 커밋 여부를 구분할 수 없기 때문이다.
 *       대신 이 테스트 전용 action 값으로 남긴 행만 @AfterEach 에서 직접 지운다(다른 테스트가 남긴 MAIL 기록은 건드리지 않는다).</li>
 *   <li>저장 실패 케이스는 실제 DB 로 재현하기 어려워 mock 저장소·트랜잭션 매니저로 recorder 를 직접 만들어 검증한다.</li>
 * </ul>
 */
@CommonApiTest
@ExtendWith(OutputCaptureExtension.class)
class OperationLogRecorderTest {

    // 업무 식별자 컬럼이 없으므로, 다른 테스트가 남긴 MAIL 행과 섞이지 않도록 이 테스트만 쓰는 action 값을 둔다.
    // 주의: 운영 action(MEMBER_JOIN 등)을 쓰면 정리 단계에서 다른 테스트의 기록까지 지울 수 있다.
    private static final String ACTION = "TEST_OPERATION_LOG";

    @Autowired
    private OperationLogRecorder recorder;
    @Autowired
    private OperationLogRepository operationLogRepository;
    @Autowired
    private PlatformTransactionManager transactionManager;

    @AfterEach
    void cleanUp() {
        // 최근 100건 제한에 걸려 남는 행이 없도록 정리는 전체 조회 후 이 테스트의 action 만 골라 지운다.
        operationLogRepository.deleteAll(operationLogRepository.findAll().stream()
                .filter(log -> ACTION.equals(log.getAction()))
                .toList());
    }

    @Test
    void success_를_SUCCESS_로_저장한다() {
        recorder.success(LogType.MAIL, ACTION, null);

        List<OperationLog> logs = findMine();
        assertThat(logs).hasSize(1);
        OperationLog saved = logs.get(0);
        assertThat(saved.getLogId()).isNotNull();
        assertThat(saved.getStatus()).isEqualTo(LogStatus.SUCCESS);
        assertThat(saved.getAction()).isEqualTo(ACTION);
        assertThat(saved.getMessage()).isNull();
        assertThat(saved.getCreatedAt()).isNotNull();
    }

    @Test
    void failed_는_예외_단순명과_메시지를_사유로_저장한다() {
        recorder.failed(LogType.MAIL, ACTION, null, new IllegalStateException("mail down"));

        OperationLog saved = findMine().get(0);
        assertThat(saved.getStatus()).isEqualTo(LogStatus.FAILED);
        assertThat(saved.getMessage()).isEqualTo("IllegalStateException: mail down");
    }

    @Test
    void failed_예외_메시지가_null_이면_예외_단순명만_저장한다() {
        // 메시지 없는 예외(NPE 등)도 원인 분류가 가능하도록 이름은 남아야 하고 "null" 문자열이 붙으면 안 된다.
        recorder.failed(LogType.MAIL, ACTION, null, new NullPointerException());

        assertThat(findMine().get(0).getMessage()).isEqualTo("NullPointerException");
    }

    @Test
    void failed_사유에_이메일_원문이_있으면_가려서_저장한다() {
        // 실제 발송 구현(SMTP)의 거부 응답처럼 예외 메시지에 수신 주소가 들어와도 원문이 DB 에 남으면 안 된다.
        recorder.failed(LogType.MAIL, ACTION, null,
                new IllegalStateException("550 5.1.1 <secret.user@example.com>: Recipient address rejected"));

        assertThat(findMine().get(0).getMessage())
                .isEqualTo("IllegalStateException: 550 5.1.1 <s***@example.com>: Recipient address rejected")
                .doesNotContain("secret.user@example.com");
    }

    @Test
    void failed_원인_예외가_null_이어도_예외_없이_UNKNOWN_으로_저장한다() {
        // 기록 서비스는 호출자에게 예외를 전파하지 않는 것이 원칙이므로, 잘못된 인자에도 기록은 남겨야 한다.
        assertThatCode(() -> recorder.failed(LogType.MAIL, ACTION, null, null)).doesNotThrowAnyException();

        assertThat(findMine().get(0).getMessage()).isEqualTo("UNKNOWN");
    }

    @Test
    void failed_사유가_500자를_넘어도_잘려서_저장된다() {
        // 컬럼 길이(500)를 넘는 예외 메시지 때문에 기록 자체가 실패하면 안 된다.
        recorder.failed(LogType.MAIL, ACTION, null, new IllegalStateException("x".repeat(1000)));

        assertThat(findMine().get(0).getMessage()).hasSize(500).startsWith("IllegalStateException: ");
    }

    @Test
    void skipped_를_SKIPPED_와_사유로_저장한다() {
        recorder.skipped(LogType.MAIL, ACTION, null, "no-email");

        OperationLog saved = findMine().get(0);
        assertThat(saved.getStatus()).isEqualTo(LogStatus.SKIPPED);
        assertThat(saved.getMessage()).isEqualTo("no-email");
    }

    @Test
    void 종류로_조회하면_최신_기록부터_나온다() {
        recorder.success(LogType.MAIL, ACTION, null);
        recorder.failed(LogType.MAIL, ACTION, null, new IllegalStateException("down"));
        recorder.skipped(LogType.MAIL, ACTION, null, "no-email");

        List<OperationLog> logs = findMine();

        assertThat(logs).extracting(OperationLog::getStatus)
                .containsExactly(LogStatus.SKIPPED, LogStatus.FAILED, LogStatus.SUCCESS);
    }

    @Test
    void 바깥_트랜잭션이_롤백돼도_기록은_남는다() {
        // 메일 발송이 실패해 호출 쪽 트랜잭션이 롤백돼도 "실패했다"는 기록은 남아야 한다(REQUIRES_NEW).
        TransactionTemplate outer = new TransactionTemplate(transactionManager);

        outer.executeWithoutResult(status -> {
            recorder.failed(LogType.MAIL, ACTION, null, new IllegalStateException("down"));
            status.setRollbackOnly();
        });

        assertThat(findMine()).hasSize(1);
    }

    @Test
    void 저장소_저장이_실패해도_예외를_던지지_않고_WARN_로그를_남긴다(CapturedOutput output) {
        // 기록 실패가 호출자에게 전파되면 메시지가 재전달되어 이미 나간 메일이 다시 발송된다.
        OperationLogRepository failingRepository = mock(OperationLogRepository.class);
        when(failingRepository.save(any(OperationLog.class))).thenThrow(new IllegalStateException("db down"));
        OperationLogRecorder unitRecorder = new OperationLogRecorder(failingRepository, stubTransactionManager());

        assertThatCode(() -> unitRecorder.success(LogType.MAIL, "MEMBER_JOIN", null))
                .doesNotThrowAnyException();

        assertThat(output.getOut())
                .contains("OPERATION_LOG_SAVE_FAILED")
                .contains("WARN")
                .contains("action=MEMBER_JOIN")
                .contains("db down");
    }

    @Test
    void 커밋_시점에_실패해도_예외를_던지지_않고_WARN_로그를_남긴다(CapturedOutput output) {
        // 제약 위반 등은 save 가 아니라 커밋 때 터진다. TransactionTemplate 을 try 로 감싼 이유가 이 경우다.
        PlatformTransactionManager failingCommit = stubTransactionManager();
        doThrow(new TransactionSystemException("commit failed")).when(failingCommit).commit(any());
        OperationLogRecorder unitRecorder = new OperationLogRecorder(mock(OperationLogRepository.class), failingCommit);

        assertThatCode(() -> unitRecorder.skipped(LogType.MAIL, "MEMBER_JOIN", null, "no-email"))
                .doesNotThrowAnyException();

        assertThat(output.getOut())
                .contains("OPERATION_LOG_SAVE_FAILED")
                .contains("commit failed");
    }

    @Test
    void 기록은_REQUIRES_NEW_전파_속성으로_트랜잭션을_연다() {
        // 통합 테스트(롤백 케이스)와 별개로, 트랜잭션 정의 자체가 REQUIRES_NEW 인지 단위 수준에서도 확인한다.
        PlatformTransactionManager tm = stubTransactionManager();
        OperationLogRecorder unitRecorder = new OperationLogRecorder(mock(OperationLogRepository.class), tm);
        ArgumentCaptor<TransactionDefinition> captor = ArgumentCaptor.forClass(TransactionDefinition.class);

        unitRecorder.success(LogType.MAIL, "MEMBER_JOIN", null);

        verify(tm).getTransaction(captor.capture());
        assertThat(captor.getValue().getPropagationBehavior()).isEqualTo(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    // 실제 트랜잭션 없이 TransactionTemplate 흐름(시작 → 콜백 → 커밋/롤백)만 돌리기 위한 가짜 매니저.
    private PlatformTransactionManager stubTransactionManager() {
        PlatformTransactionManager tm = mock(PlatformTransactionManager.class);
        when(tm.getTransaction(any())).thenReturn(new SimpleTransactionStatus());
        return tm;
    }

    // 종류별 최근 100건(최신순)에서 이 테스트가 남긴 행만 고른다. 순서는 저장소 쿼리의 logId 내림차순을 그대로 따른다.
    // 주의: 테스트 하나가 남기는 행은 최대 3건이고 직전에 저장되므로 최근 100건 안에 항상 들어온다.
    private List<OperationLog> findMine() {
        return operationLogRepository.findTop100ByLogTypeOrderByLogIdDesc(LogType.MAIL).stream()
                .filter(log -> ACTION.equals(log.getAction()))
                .toList();
    }
}
