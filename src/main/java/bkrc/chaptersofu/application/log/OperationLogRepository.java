package bkrc.chaptersofu.application.log;

import bkrc.chaptersofu.domain.log.LogType;
import bkrc.chaptersofu.domain.log.OperationLog;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

/**
 * 공통 로그 저장소. 기존 모듈과 같이 application 패키지에 JpaRepository 로 둔다.
 */
public interface OperationLogRepository extends JpaRepository<OperationLog, Long> {

    // 종류별 최근 기록 조회(예: 최근 메일 발송 결과 100건). 업무 식별자 컬럼이 없으므로 종류·시간 순으로만 조회한다.
    List<OperationLog> findTop100ByLogTypeOrderByLogIdDesc(LogType logType);
}
