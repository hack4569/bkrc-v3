package bkrc.chaptersofu.application.coupon.dlt;

import bkrc.chaptersofu.application.coupon.required.IssuanceDltLogRepository;

// 주의: application 계층이 adapter(kafka) 클래스를 직접 참조하므로 ArchitectureTest 의 계층 규칙을 위반한다.
//       포트 인터페이스(application)로 분리하기 전까지의 임시 상태다.
import bkrc.chaptersofu.application.coupon.required.IssuanceRequestPublisher;
import bkrc.chaptersofu.application.coupon.required.IssuanceRequested;
import bkrc.chaptersofu.domain.coupon.IssuanceDltLog;
import bkrc.chaptersofu.domain.coupon.IssuanceDltStatus;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.json.JsonMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

@Service
public class IssuanceDltReplayService {

    private static final int MAX_REPLAY_COUNT = 100;

    private final IssuanceDltLogRepository issuanceDltLogRepository;
    private final IssuanceRequestPublisher issuanceRequestPublisher;
    // Jackson 2 JsonMapper. findAndAddModules 로 클래스패스의 JavaTimeModule/ParameterNamesModule 을 자동 등록해
    // LocalDateTime 필드와 기본 생성자 없는 IssuanceRequested 를 역직렬화할 수 있게 한다.
    private final JsonMapper jsonMapper = JsonMapper.builder().findAndAddModules().build();

    public IssuanceDltReplayService(
            IssuanceDltLogRepository issuanceDltLogRepository,
            IssuanceRequestPublisher issuanceRequestPublisher
    ) {
        this.issuanceDltLogRepository = issuanceDltLogRepository;
        this.issuanceRequestPublisher = issuanceRequestPublisher;
    }

    @Transactional
    public int replay(List<Long> ids) {
        List<Long> selectedIds = ids.stream().distinct().toList();
        if (selectedIds.isEmpty()) {
            throw new IllegalArgumentException("At least one DLT log id is required");
        }
        if (selectedIds.size() > MAX_REPLAY_COUNT) {
            throw new IllegalArgumentException(
                    "At most " + MAX_REPLAY_COUNT + " DLT logs can be replayed");
        }

        List<IssuanceDltLog> logs = issuanceDltLogRepository.findAllByIdForUpdate(selectedIds).stream()
                .sorted(Comparator.comparing(IssuanceDltLog::getReceivedAt))
                .toList();
        if (logs.size() != selectedIds.size()) {
            throw new IllegalStateException("Some DLT logs were not found");
        }

        List<IssuanceRequested> events = new ArrayList<>();
        for (IssuanceDltLog log : logs) {
            if (log.getStatus() != IssuanceDltStatus.PENDING) {
                throw new IllegalStateException(
                        "Only pending DLT logs can be replayed: " + log.getId());
            }
            events.add(toEvent(log));
        }
        for (int i = 0; i < logs.size(); i++) {
            issuanceRequestPublisher.publishAndWait(events.get(i));
            logs.get(i).setStatus(IssuanceDltStatus.REPLAYED);
        }
        return logs.size();
    }

    private IssuanceRequested toEvent(IssuanceDltLog log) {
        // Jackson 2 의 readValue 는 checked 예외(JsonProcessingException)를 던지므로(Jackson 3 은 unchecked) 감싸서 전파한다.
        // 런타임 예외로 던져야 @Transactional 이 롤백되어 일부 로그만 REPLAYED 로 바뀌는 상황을 막을 수 있다.
        try {
            return jsonMapper.readValue(log.getPayload(), IssuanceRequested.class);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("DLT payload 를 역직렬화할 수 없습니다. id=" + log.getId(), e);
        }
    }
}
