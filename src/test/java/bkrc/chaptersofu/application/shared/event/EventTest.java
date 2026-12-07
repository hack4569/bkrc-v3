package bkrc.chaptersofu.application.shared.event;

import bkrc.chaptersofu.application.like.event.payload.BookLikeEventPayload;
import bkrc.chaptersofu.application.required.event.Event;
import bkrc.chaptersofu.application.required.event.EventPayload;
import bkrc.chaptersofu.application.required.event.EventType;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Event JSON 직렬화/역직렬화 공통 동작 검증.
 * CouponIssuedEventPayload 가 RabbitMQ 발급 경로와 함께 삭제되어, 남아 있는 BookLikeEventPayload 로 검증한다.
 */
class EventTest {
    @Test
    void JSON에서_타입과_payload를_복원한다() {
        LocalDateTime createdAt = LocalDateTime.of(2026, 10, 11, 12, 0);
        // bookId 는 Long 필드이므로 1L 로 넘긴다(int 리터럴은 Long 으로 자동 박싱되지 않아 컴파일 오류가 난다).
        Event<EventPayload> source = Event.of(EventType.BOOK_LIKE,
                new BookLikeEventPayload(1L, 2L, createdAt, 1));
        String json = source.toJson();

        assertThat(Event.typeFromJson(json)).isEqualTo(EventType.BOOK_LIKE);
        Event<EventPayload> restored = Event.fromJson(json, BookLikeEventPayload.class);
        assertThat(restored.getType()).isEqualTo(EventType.BOOK_LIKE);
        assertThat(restored.getPayload()).isInstanceOfSatisfying(BookLikeEventPayload.class, payload -> {
            assertThat(payload.getBookId()).isEqualTo(1L);
            assertThat(payload.getMemberId()).isEqualTo(2L);
            assertThat(payload.getCreatedAt()).isEqualTo(createdAt);
            assertThat(payload.getDelta()).isEqualTo(1);
        });
    }
}
