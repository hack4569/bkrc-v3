# 외부 API 클라이언트 세부 규칙 (bkrc-v3)

SKILL.md 체크리스트로 판단이 애매할 때 읽는다. 각 규칙에 이유를 적었으니, 규칙이 딱 맞지 않으면 이유로 판단한다.

## 목차
1. 포트 설계
2. 클라이언트 구조
3. 응답 처리와 예외
4. 공급자 선택 (`@ConditionalOnProperty`)
5. 장애 대응 (Resilience4j)
6. 설정 파일
7. 테스트
8. 하지 말 것

## 1. 포트 설계

- 위치: `application/required/`. 알림처럼 묶음이 있으면 하위 패키지(`required/notification/`)를 쓴다.
- 이름은 "무엇을 하는가"로 짓는다(`BookInfo`, `Ai`, `BatchNotifier`). 공급자 이름(`Yes24`, `Slack`)을 넣지 않는다. 공급자를 바꿀 때 포트와 서비스 코드가 바뀌지 않게 하기 위해서다.
- 파라미터·반환 타입은 도메인 모델(`domain/...`)이나 `application/required`의 record만 쓴다. 외부 DTO를 반환하면 application 계층이 공급자 형식에 묶인다.
- 실패 계약을 Javadoc에 적는다. 예: `BatchNotifier`는 "구현체가 예외를 던질 수 있으니 호출자가 잡아야 한다"고 적어 두었다.

## 2. 클라이언트 구조

`Yes24Client`의 생성자 2개 패턴을 그대로 쓴다.

- 운영 생성자 (`@Autowired`, public):
  - `RestClient.Builder restClientBuilder`를 주입받는다. Spring Boot가 주는 Builder는 프로토타입이라 다른 클라이언트 설정과 섞이지 않고, 메트릭 관측 설정이 포함된다.
  - `@Value("${foo.host}")`, `@Value("${foo.api-key}")`, `@Value("${external-api.foo.connect-timeout:2s}") Duration`, `@Value("${external-api.foo.read-timeout:5s}") Duration`.
  - `SimpleClientHttpRequestFactory`에 타임아웃을 설정하고 `.requestFactory(...)`로 붙인다.
  - 모든 요청에 필요한 인증은 `.defaultHeader(...)`로 한 번만 넣는다.
  - `.requestInterceptor(new ExternalApiLoggingInterceptor("foo"))`. 이 인터셉터는 path만 남기고 query string과 본문은 남기지 않으므로 키가 쿼리에 있어도 안전하다. 단 **URL 경로 자체가 비밀(웹훅)이면 붙이지 않는다**.
- 테스트 생성자 (package-private, 애노테이션 없음): `FooClient(RestClient fooApi, ...)`. 운영에서는 `@Autowired` 생성자만 쓰이므로 빈 생성자 선택 충돌이 없다.
- 경로·페이지 크기 등 상수는 `private static final`로 클래스 상단에 둔다.
- 메서드 구조: `validateXxx(입력)` → `try { 호출 → 업무 오류 확인 → Mapper 변환 } catch ...`.
- URI는 `uriBuilder -> uriBuilder.path(...).queryParam(...).build()`로 만든다. 문자열 결합은 인코딩 오류와 주입 위험이 있다.

## 3. 응답 처리와 예외

- 응답 DTO는 record에 `@JsonIgnoreProperties(ignoreUnknown = true)`를 붙인다. 공급자가 필드를 추가해도 역직렬화가 깨지지 않는다. 중첩 객체도 각각 붙인다.
- 지금 쓰는 필드만 선언한다. 안 쓰는 필드를 다 옮기면 공급자 스펙 변경에 불필요하게 영향을 받는다.
- HTTP 성공 ≠ 업무 성공. `response == null || !Boolean.TRUE.equals(response.success())`를 확인한다. `Boolean.TRUE.equals`는 null 안전 비교다.
- "데이터 없음"은 정상 흐름이다.
  - 404로 오면 `catch (HttpClientErrorException.NotFound e) { return List.of(); }` (스테디셀러 방식).
  - 404 본문에 오류 코드가 담기면 `.onStatus(code -> code.value() == 404, (req, res) -> { })`로 예외를 막고 본문의 코드를 비교한다 (검색 방식).
  - 이렇게 바꾼 이유와 부작용(경로 오타도 빈 목록이 됨)을 주석으로 남긴다.
- 예외 변환 순서:
  ```
  catch (FooClientException e) { throw e; }        // 이미 변환된 예외는 그대로
  catch (HttpClientErrorException.NotFound e) {...} // 의미 있는 상태 코드만 개별 처리
  catch (Exception e) { throw new FooClientException("무엇이 실패했는지 + 식별자", e); }
  ```
- 예외 메시지에 식별자(isbn, query)는 넣되 API 키, 토큰, 전체 URL은 넣지 않는다. `BatchJobReportListener`가 Slack으로 보내기 전에 쿼리 문자열을 지우지만, 처음부터 넣지 않는 것이 안전하다.
- `FooClientException`은 `adapter/client/foo/`에 두는 `RuntimeException`이다. HTTP 응답 코드가 필요하면(사용자에게 503을 보여야 하면) `domain`의 `BusinessException` + `ErrorCode`(접두어 확인 후 추가)를 쓰는 방식도 있다(`AladinClientException` 참고). 어느 쪽인지 설계 설명 때 정한다.
- Mapper는 `final` + private 생성자 + 정적 메서드. `Objects.requireNonNull`로 입력을 검증하고, null 컬렉션은 `List.of()`로 바꾼다. 하위 로직이 null을 다루지 않게 하기 위해서다.

## 4. 공급자 선택

- 같은 포트를 구현하는 클라이언트가 둘 이상이면 둘 다 빈이 되어 주입이 실패한다.
- `@ConditionalOnProperty(name = "book-info.provider", havingValue = "foo")`로 선택한다. 기본 공급자만 `matchIfMissing = true`를 둔다(현재 `AladinClient`).
- yml의 `book-info.provider: ${BOOK_INFO_PROVIDER:yes24}` 기본값을 바꾸는지는 사용자에게 확인한다. 운영 동작이 바뀌기 때문이다.
- 새 포트라면 구현체가 하나뿐이므로 조건이 필요 없다.

## 5. 장애 대응

- 사용자 요청 처리 중에 호출되는 API(GPT 요약, 실시간 검색)는 Retry + CircuitBreaker를 단다. 외부 장애가 응답 지연과 스레드 고갈로 번지는 것을 막는다.
- 애노테이션은 포트 구현 메서드에 단다(`Gpt` 방식). 같은 클래스 내부 호출에는 AOP가 적용되지 않으므로 private 메서드에 달지 않는다.
- `fallbackMethod`는 원래 파라미터 + `Throwable`을 받고, 빈 값(`List.of()`, `""`, `X.empty()`)을 반환하며 `log.warn`을 남긴다.
- yml `resilience4j.circuitbreaker.instances.foo`, `resilience4j.retry.instances.foo`를 기존 `gpt` 값을 참고해 추가한다. 4xx(잘못된 요청)는 재시도해도 같으므로, 필요하면 `ignoreExceptions`로 제외한다.
- 배치 전용 호출은 Spring Batch의 skip/retry가 대신하므로 보통 달지 않는다.

## 6. 설정 파일

`src/main/resources/application.yml`:
```yaml
foo:
  host: https://api.foo.com
  api-key: ${FOO_API_KEY:}      # 기본값을 비워 두면 키가 없는 환경에서도 기동된다
external-api:
  foo:
    connect-timeout: 2s
    read-timeout: 5s
```
- 비밀값은 반드시 `${ENV}`로. 키가 없으면 기동이 실패해야 하는 경우만 기본값 없이 `${FOO_API_KEY}`로 쓴다(테스트 yml에 더미 값을 넣어야 한다).
- 키가 없을 때 기능을 끄는 방식(Slack처럼 "미설정이면 로그만")이 가능하면 그쪽을 우선한다. 로컬·테스트 환경이 키 없이 돌아가기 때문이다.
- `.env`는 사용자 파일이다. 직접 쓰지 말고 "`FOO_API_KEY`를 `.env`에 추가하세요"라고 보고한다.
- `docker-compose.yml`이 앱 컨테이너에 환경 변수를 넘기고 있다면 같은 이름을 추가해야 하는지 확인한다.

## 7. 테스트

- 클래스: `src/test/java/bkrc/chaptersofu/adapter/client/foo/FooClientTest.java`. 스프링 컨텍스트 없이 단위 테스트로 만든다.
- 준비:
  ```java
  RestClient.Builder builder = RestClient.builder().baseUrl("https://api.foo.com").defaultHeader("X-Api-Key", "test-api-key");
  MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
  FooClient client = new FooClient(builder.build(), ...);
  ```
  `bindTo(builder)` 후에 `build()`해야 요청이 가로채진다.
- 기대 요청: `server.expect(requestTo("전체 URL + 쿼리")).andExpect(header(...)).andRespond(withSuccess(json, APPLICATION_JSON))`. 쿼리 파라미터 순서까지 URL로 검증해 규격 위반을 잡는다.
- 응답 JSON은 테스트 안의 private 메서드(텍스트 블록)로 둔다. 실제 API 문서의 예시를 줄여서 쓴다. 실제 개인 데이터나 키는 넣지 않는다.
- 최소 시나리오:
  1. 정상 응답을 도메인 모델로 변환한다 (핵심 필드 assert)
  2. 결과 없음/마지막 페이지가 빈 목록이 된다
  3. 429 또는 5xx가 `FooClientException`이 된다
  4. `success=false` 업무 오류가 `FooClientException`이 된다
  5. 잘못된 입력은 호출 전에 `IllegalArgumentException` (`RestClient.create()`로 만든 클라이언트 사용)
- 마지막에 `server.verify()`로 기대한 요청이 실제로 나갔는지 확인한다.
- 메서드 이름은 한국어 snake(`검색_결과가_없으면_빈_목록을_반환한다`), 의도는 한국어 주석.

## 8. 하지 말 것

- `RestClient.builder()`/`new RestTemplate()`을 직접 생성하기 (Builder 주입을 쓴다)
- 타임아웃 없이 호출하기
- API 키를 코드·yml 기본값·테스트에 실제 값으로 넣기, 로그에 URL 전체를 남기기
- 서비스(application)에서 외부 DTO를 직접 다루기
- 모든 예외를 `catch (Exception e) { return List.of(); }`로 삼키기 (장애가 "데이터 없음"으로 숨겨진다)
- 테스트에서 실제 외부 API 호출하기
