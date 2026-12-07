---
name: external-api-client
description: bkrc-v3에 새 외부 HTTP API 연동(도서 공급자, AI, 알림 웹훅, 결제·지도 등 서드파티 REST API)을 추가하거나 기존 공급자를 교체할 때 사용한다. RestClient 생성, 타임아웃, ExternalApiLoggingInterceptor, application/required 출력 포트, 응답 DTO·Mapper, 공급자 전용 예외, Resilience4j, application.yml·.env 설정, MockRestServiceServer 테스트까지 기존 Yes24Client/SlackBatchNotifier/Gpt 패턴 그대로 만든다. "OO API 연동해줘", "OO Open API 붙여줘", "알라딘 대신 OO로 바꿔줘", "웹훅으로 알림 보내줘", "외부 서비스 호출 추가"처럼 외부 시스템을 HTTP로 호출하는 요청이면 반드시 사용한다.
---

# bkrc-v3 외부 API 연동

외부 API 연동은 이 저장소에서 가장 자주 반복된 작업이다(알라딘 → YES24 교체, GPT, Slack 웹훅). 매번 같은 실수가 나왔던 부분(타임아웃 누락, API 키 로그 노출, HTTP 200 안의 업무 오류, 마지막 페이지 404)을 이 문서가 막는다.

코드는 이 문서에 복사하지 않는다. 항상 아래 기준 파일을 읽고 그 스타일을 따른다. 기준 파일과 이 문서가 다르면 **기준 파일을 따르고** 차이를 사용자에게 알린다.

## 1. 시작 전에 확정할 입력

요청에 없는 항목만 한 번에 모아 질문한다. 나머지는 기본값을 쓰고 완료 보고에 적는다.

| 항목 | 기본값 |
|---|---|
| 공급자 이름 (패키지·로그용 소문자, 예: `kyobo`) | 필수 |
| 호출할 API 목록 (메서드, 경로, 파라미터, 응답 예시) | 필수. API 문서 링크나 응답 JSON 예시를 받는다 |
| 인증 방식 (헤더 키, Bearer, 쿼리 파라미터, URL 자체가 비밀) | 필수 |
| 기존 포트를 구현하는가, 새 포트가 필요한가 | `BookInfo`/`Ai`/`BatchNotifier`에 맞으면 기존 포트 |
| 기존 공급자와 교체 가능해야 하는가 | 같은 포트 구현체가 둘 이상이면 `@ConditionalOnProperty`로 선택 |
| 타임아웃 | connect 2s, read 5s (AI처럼 응답이 긴 API는 read를 늘린다) |
| 장애 대응 | 사용자 요청 경로에서 호출되면 Retry + CircuitBreaker + fallback, 배치 전용이면 없음 |

API 문서에서 반드시 확인할 것: 페이지 크기 허용 범위, 결과 없음·마지막 페이지의 응답 형태(404인지, 200 + 빈 배열인지, 200 + 오류 코드인지), 호출 한도(429).

## 2. 기준 파일 (작성 전에 반드시 읽는다)

경로는 `src/main/java/bkrc/chaptersofu/` 기준이다.

| 만들 것 | 기준 파일 | 따를 점 |
|---|---|---|
| 출력 포트 | `application/required/BookInfo.java`, `application/required/notification/BatchNotifier.java` | 공급자에 독립적인 이름과 도메인 타입만 사용 |
| 클라이언트 | `adapter/client/yes24/Yes24Client.java` | 생성자 2개 패턴, 타임아웃, 인터셉터, 업무 오류 확인, 예외 변환 |
| 비밀 URL 클라이언트 | `adapter/client/slack/SlackBatchNotifier.java` | URL이 비밀이면 인터셉터를 붙이지 않음, 미설정 시 로그만 |
| 공통 로깅 | `adapter/client/ExternalApiLoggingInterceptor.java` | 수정하지 않고 `new ExternalApiLoggingInterceptor("공급자")`로 사용 |
| 응답 DTO | `adapter/client/yes24/dto/Yes24Response.java` | record + `@JsonIgnoreProperties(ignoreUnknown = true)` |
| Mapper | `adapter/client/yes24/mapper/Yes24BookMapper.java` | `final` 클래스 + private 생성자 + 정적 `toX`/`toXs` |
| 예외 | `adapter/client/yes24/Yes24ClientException.java` | `RuntimeException` 상속, 메시지·원인 생성자 2개 |
| 장애 대응 | `adapter/client/gpt/Gpt.java` + `application.yml`의 `resilience4j` | `@Retry` + `@CircuitBreaker(fallbackMethod)`, fallback은 빈 값 + warn 로그 |
| 테스트 | `src/test/.../adapter/client/yes24/Yes24ClientTest.java`, `slack/SlackBatchNotifierTest.java` | `MockRestServiceServer.bindTo(builder)` |

**따라 하지 말 것**: `GptClient`의 필드 `@Value` + `@PostConstruct` + `RestClient.builder()` 직접 생성 방식. Spring Boot가 주입하는 `RestClient.Builder`를 쓰지 않아 관측(observation) 설정이 빠지고, 테스트용 생성자가 없어 MockRestServiceServer로 검증할 수 없다. 새 코드는 `Yes24Client` 방식만 쓴다.

## 3. 생성·수정할 파일 (공급자 `Foo`, 패키지 `foo`)

```
application/required/FooPort.java                     출력 포트 (기존 포트를 구현하면 생략)
adapter/client/foo/FooClient.java                     포트 구현체
adapter/client/foo/FooClientException.java            공급자 전용 예외
adapter/client/foo/dto/FooResponse.java               응답 DTO (요청 본문이 있으면 FooRequest.java)
adapter/client/foo/mapper/FooXxxMapper.java           외부 DTO → 도메인 모델 변환 (변환이 단순하면 생략 가능)
src/main/resources/application.yml                    foo.host, foo.api-key, external-api.foo.*, (필요 시) resilience4j.*
src/test/resources/application-test.yml               테스트 컨텍스트가 필수 프로퍼티를 요구하면 더미 값 추가
src/test/.../adapter/client/foo/FooClientTest.java    MockRestServiceServer 테스트
src/test/.../adapter/client/foo/mapper/FooXxxMapperTest.java  매핑 규칙이 있으면
```

## 4. 작업 순서

1. 1절 입력을 확정하고, AGENTS.md 규칙대로 **구현 전에 설계와 장단점을 간단히 설명**한다(포트 재사용 여부, 공급자 선택 방식, 장애 대응 범위).
2. 2절 기준 파일을 읽는다. 세부 규칙은 `references/client-rules.md`를 읽는다.
3. 안쪽부터 만든다: 포트 → 응답 DTO → Mapper → 예외 → 클라이언트 → 설정 → 테스트.
4. 새 코드에는 목적·이유·주의점을 설명하는 **한국어 주석**을 단다. 특히 외부 API의 특이 동작(404의 의미, 업무 오류 코드)은 반드시 주석으로 남긴다. 다음 사람이 "왜 404를 빈 목록으로 바꾸지?"라고 묻게 되기 때문이다.
5. 테스트 실행: `./gradlew test --tests "bkrc.chaptersofu.adapter.client.foo.*"`. 실패하면 고치고, 끝내 실패하면 출력과 함께 보고한다.
6. 포트를 쓰는 기존 서비스가 있으면 함께 실행: 예) `BookInfo`라면 `--tests "bkrc.chaptersofu.application.bkrc.*"`.
7. 5절 체크리스트를 확인하고 6절 형식으로 보고한다.

참고: PostToolUse 훅이 `src/main/java`의 새 클래스마다 테스트를 요구한다. `dto/`, `*Exception`, 인터페이스, record는 훅이 제외한다. Mapper는 매핑 규칙이 있으면 테스트를 만들고, 필드 복사만 하면 클라이언트 테스트에서 함께 검증한다고 설명하고 건너뛴다.

## 5. 완료 체크리스트

- [ ] 포트(`application/required`)는 외부 DTO나 `RestClient` 타입을 노출하지 않는다. 공급자를 바꿔도 서비스 코드가 바뀌지 않아야 한다.
- [ ] `RestClient.Builder`를 주입받고, `SimpleClientHttpRequestFactory`로 connect/read 타임아웃을 설정했다. 기본값은 무한 대기라 외부 장애가 스레드 고갈로 번진다.
- [ ] 타임아웃은 `@Value("${external-api.foo.connect-timeout:2s}") Duration` 형식으로 기본값과 함께 읽는다.
- [ ] `ExternalApiLoggingInterceptor("foo")`를 붙였다. 단, URL 경로에 비밀이 있으면(웹훅) 붙이지 않았다.
- [ ] API 키는 `${FOO_API_KEY:}` 환경 변수로만 주입하고, yml·코드·테스트·로그·예외 메시지에 실제 값이 없다. `.env`에는 키 이름만 안내하고 값은 사용자가 넣는다.
- [ ] 테스트용 package-private 생성자 `FooClient(RestClient, ...)`가 있고, 운영 생성자에 `@Autowired`를 붙였다.
- [ ] HTTP 200 응답 안의 업무 실패(`success=false`, 오류 코드)를 확인한다.
- [ ] "결과 없음"과 "마지막 페이지 초과"를 실패가 아니라 빈 목록으로 처리한다(문서에서 확인한 응답 형태 기준). 배치 Reader가 예외를 받으면 같은 페이지를 반복 skip 하다 실패한다.
- [ ] 그 외 예외(네트워크, 역직렬화, 4xx/5xx)는 `FooClientException`으로 감싸고 원인 예외를 보존했다. 이미 `FooClientException`이면 다시 감싸지 않는다.
- [ ] 입력값 검증(페이지 크기, 형식)은 호출 전에 `IllegalArgumentException`으로 거부한다.
- [ ] 같은 포트 구현체가 둘 이상이면 `@ConditionalOnProperty`로 하나만 빈이 된다. 둘 다 등록되면 기동이 실패한다.
- [ ] 사용자 요청 경로에서 호출되면 Resilience4j 인스턴스를 yml에 추가하고 fallback이 빈 값을 반환한다.
- [ ] 테스트: 정상 변환, 요청 URL·헤더 검증, 결과 없음, 오류 응답(429/5xx) 예외, 입력 검증 실패.

## 6. 완료 보고 형식

1. 생성·수정한 파일 목록 (계층별)
2. 추가한 설정 키와 사용자가 직접 넣어야 할 환경 변수 이름 (값은 적지 않는다)
3. 외부 API 특이 동작과 그 처리 방식 (예: 마지막 페이지 404 → 빈 목록)
4. 테스트 실행 결과 (통과/실패 수, 실패 시 출력)
5. 기본값으로 정한 항목
6. 장점, 단점, 제약 사항 (AGENTS.md 규칙). 예: 실제 API로는 호출하지 않았으므로 운영 키로 한 번 수동 확인이 필요함
