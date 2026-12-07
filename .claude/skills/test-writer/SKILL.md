---
name: test-writer
description: bkrc-v3에서 테스트 코드(JUnit5·AssertJ·Mockito)를 작성하거나 보강할 때 사용한다. 도메인 단위 테스트, 서비스 단위 테스트, provided 포트 통합 테스트(@CommonApiTest), 컨트롤러, 외부 API 클라이언트(MockRestServiceServer), Kafka 컨슈머, Redis Lua 연동, Spring Batch 리스너·Reader까지 계층별로 이 프로젝트의 기존 테스트 스타일 그대로 만든다. "테스트 작성해줘", "테스트 추가", "테스트 코드 짜줘", "커버리지 올려줘", "이 클래스 검증해줘", "경계값 테스트", 새 클래스 생성 후 PostToolUse 훅이 테스트 작성을 요구할 때 반드시 사용한다.
---

# bkrc-v3 테스트 작성

이 저장소의 테스트는 "무엇을 검증하고 무엇을 검증하지 않는지"를 명확히 적는 스타일이다.
기준 테스트 파일을 먼저 읽고 따르며, 이 문서와 기준 파일이 다르면 **기준 파일을 따르고** 차이를 알린다.
AGENTS.md 규칙에 따라 테스트에도 한국어 주석으로 목적·이유·주의점을 남긴다.

## 1. 시작 전 확인

1. 대상 클래스를 끝까지 읽고 **어느 계층인지**(domain / application 서비스 / provided 포트 / adapter 하위 패키지) 판단한다.
2. 대응 테스트 경로를 정한다: `src/main/java/a/b/Foo.java` → `src/test/java/a/b/FooTest.java`.
   이미 있으면 새로 만들지 말고 기존 파일에 케이스를 추가한다.
3. 대상이 의존하는 포트·협력 객체를 확인하고, 아래 2장의 표에서 테스트 방식을 고른다.
4. 검증할 케이스를 먼저 목록으로 뽑는다: 정상 경로, 실패/예외 경로(`ErrorCode`까지), 경계값(정각·0·null·최대값), 멱등/재시도.

## 2. 계층별 테스트 방식

| 대상 | 방식 | 기준 파일 (`src/test/java/bkrc/chaptersofu/`) |
|---|---|---|
| 도메인 엔티티·값 객체 | 스프링 없는 순수 단위 테스트 | `domain/coupon/CouponTest.java` |
| application 서비스(포트 의존) | 생성자에 `mock(...)` 주입 후 `new`로 직접 생성 | `application/outbox/OutboxRecoverySchedulerTest.java` |
| provided 포트 (DB 연동 유스케이스) | `@CommonApiTest` + `@Transactional`, `flush()/clear()` 후 검증 | `application/coupon/provided/CouponRegisterTest.java` |
| 컨트롤러(webapi) | 포트를 mock으로 주입하고 컨트롤러 메서드 직접 호출 | `adapter/webapi/CouponApiTest.java` |
| 외부 API 클라이언트 | `MockRestServiceServer.bindTo(builder)` + `server.verify()` | `adapter/client/yes24/Yes24ClientTest.java` |
| Batch 리스너·Processor 등 | `JobExecution`/`StepExecution`을 직접 만들고 `ArgumentCaptor`로 검증 | `adapter/batch/BatchJobReportListenerTest.java` |
| Kafka 발급 저장(멱등) | writer 를 mock 하고 제약 위반 시 삼킴/전파 분기 검증 | `adapter/messaging/kafka/IssuanceWriterTest.java` |
| 메시지 컨슈머/핸들러 | 협력 객체를 mock 하고 `Event.of(...)`(또는 컨슈머면 직렬화된 메시지)를 리스너/핸들러 메서드에 직접 넣어 호출. 지원 여부·위임·멱등·역직렬화 실패를 검증 | `adapter/messaging/handler/LikeEventHandlerTest.java` |
| Redis 저장소 | `StringRedisTemplate`을 mock 하여 **Lua 키·인자, 캐시 HIT/LOAD 분기**만 검증 | `application/coupon/CouponRedisRepositoryTest.java`, `adapter/persistence/redis/RedisLikeCountStoreTest.java` |

세부 규칙:

- **단위 테스트를 우선한다.** 스프링 컨텍스트(`@CommonApiTest`)는 JPA 매핑·트랜잭션·쿼리처럼 실제 DB(H2, MySQL 모드)가 필요한 경우에만 쓴다. 느리고, Redis/RabbitMQ가 mock(`adapter/config/TestConfig`)이라 그 경로는 어차피 검증되지 않는다.
- `@CommonApiTest`에서는 Kafka 리스너가 자동 시작되지 않는다(`application-test.yml`의 `app.kafka.listener.auto-startup: false`). 소비 로직은 컨슈머 단위 테스트로 검증한다.
- provided 포트 테스트가 해당 서비스 구현 테스트를 대신한다(crud-scaffold 규칙). 훅이 `XQueryServiceTest`를 요구해도 포트 테스트가 있으면 그 이유를 설명하고 건너뛴다.
- Redis Lua 스크립트 **자체의 원자성·경계 동작**은 mock으로 검증할 수 없다. 현재 Testcontainers 의존성이 없으므로, 필요하면 테스트에서 검증하지 못한 범위를 클래스 주석과 보고에 명시하고 의존성 추가는 사용자에게 제안만 한다(임의로 `build.gradle`을 바꾸지 않는다).
- 엔티티 ID가 IDENTITY라 영속화 전에 필요하면 `ReflectionTestUtils.setField(entity, "xxxId", 1L)`로 지정하고 이유를 주석으로 남긴다.

## 3. 작성 규칙

- **라이브러리**: JUnit5, AssertJ(`assertThat`, `assertThatThrownBy`, `catchThrowableOfType`), Mockito(`mock`, `when`, `verify`, `verifyNoInteractions`, `ArgumentCaptor`). 다중 입력은 `@ParameterizedTest` + `@CsvSource`.
- **이름**: 테스트 클래스는 `대상클래스명Test`, 메서드는 한국어 snake 문장 (`발급_시작_시각_정각에도_발급할_수_있다`). `@DisplayName`은 쓰지 않는다.
- **클래스 Javadoc**: 무엇을 검증하는지, 무엇은 범위 밖인지(예: "재고 차감은 issue.lua 담당이라 범위 밖")를 적는다.
- **시간**: `LocalDateTime.now()`에 기대지 말고 `private static final LocalDateTime NOW = LocalDateTime.of(...)` 같은 고정 시각을 쓴다. 대상이 `Clock`을 받으면 `Clock.fixed(...)`를 주입한다. 경계는 `plusSeconds(1)`, `minusNanos(1)`처럼 양쪽을 다 본다.
- **예외 검증**: 커스텀 예외는 타입만이 아니라 `getErrorCode()`까지 단언한다.
- **given/when/then**: 빈 줄로 구분하고, 주석은 "왜 이 케이스가 중요한가"를 쓴다(코드를 반복하는 주석은 쓰지 않는다).
- **헬퍼**: 반복 생성은 테스트 클래스 안의 `private` 팩토리 메서드(`쿠폰(LocalDateTime)`, `message(Long)`)로 뺀다. 여러 테스트가 공유하면 `domain/x/XFixture`를 만든다.
- **하나의 테스트 = 하나의 동작**. 여러 API를 한 메서드에서 모두 단언하지 않는다.

## 4. 실행과 보고

1. 작성한 테스트만 실행한다: `./gradlew test --tests '*FooTest'` (여러 개면 `--tests` 반복).
2. 실패하면 원인이 테스트인지 대상 코드인지 판단한다. **대상 코드의 버그라면 테스트를 맞춰 고치지 말고** 사용자에게 버그로 보고한다.
3. 결과(통과/실패 수, 실패 메시지)를 그대로 보고한다. 실행하지 못했으면 실행하지 못했다고 말한다.

## 5. 현재 알려진 문제 (2026-12-07 확인, 작업 전 다시 확인할 것)

- 오래된 테스트 컴파일 오류는 정리되었다(MemberCoupon/RabbitMQ 쿠폰 경로 → Issuance/Kafka 기준으로 재작성).
- `ArchitectureTest`의 두 순환 의존 규칙은 **운영 코드의 실제 순환 때문에 `@ArchIgnore`로 꺼져 있다**. 이 영역에 새 의존을 추가할 때 순환을 더 늘리지 않도록 주의한다.
  - domain: `aladin.BookComment` ↔ `book.Book`
  - application: `aladin.provided.AladinFinder`(BkrcRequest 사용) ↔ `bkrc.BookRecommendationService`(BookRecommender 구현)
- 위 문제가 해결되면 이 절을 갱신하거나 삭제한다.
