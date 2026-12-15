# 쿠폰 지급(선착순 발급) 로직 상세 분석

> 분석 기준: `master` 브랜치 (커밋 `7872ca7`), 2026-12-07
> 범위: 쿠폰 생성 → 다운로드(발급) → Kafka 비동기 저장 → DLT 처리 → 보유 쿠폰 조회/사용

---

## 목차

1. [한눈에 보는 구조](#1-한눈에-보는-구조)
2. [관련 파일 지도](#2-관련-파일-지도)
3. [데이터 모델](#3-데이터-모델)
4. [Redis 키 설계](#4-redis-키-설계)
5. [쿠폰 생성 흐름](#5-쿠폰-생성-흐름)
6. [쿠폰 다운로드(발급) 흐름 — 동기 구간](#6-쿠폰-다운로드발급-흐름--동기-구간)
7. [Kafka 비동기 저장 흐름](#7-kafka-비동기-저장-흐름)
8. [실패 처리: 재시도 · DLT · 재발행](#8-실패-처리-재시도--dlt--재발행)
9. [보유 쿠폰 조회 · 사용 흐름](#9-보유-쿠폰-조회--사용-흐름)
10. [에러 코드 매핑](#10-에러-코드-매핑)
11. [설정값 정리](#11-설정값-정리)
12. [정합성 보장 분석 (어디서 무엇이 막히는가)](#12-정합성-보장-분석-어디서-무엇이-막히는가)
13. [장애 시나리오별 동작](#13-장애-시나리오별-동작)
14. [발견된 문제점 · 리스크](#14-발견된-문제점--리스크)
15. [개선 제안 (우선순위순)](#15-개선-제안-우선순위순)

---

## 1. 한눈에 보는 구조

핵심 설계는 **"발급 가능 여부는 Redis에서 원자적으로 결정하고, DB 저장은 Kafka로 비동기 분리"** 이다.

```mermaid
flowchart LR
    C[Client] -->|POST /v1/coupons/{id}/download| API[CouponApi]
    API --> SVC[CouponModifyService.download]
    SVC -->|1. 품절 fast-path| CAF[(Caffeine 로컬 캐시<br/>TTL 1s)]
    CAF -.miss.-> RSO[(Redis<br/>coupon:{id}:sold_out)]
    SVC -->|2. 쿠폰 정책 조회| RC[(Redis 캐시<br/>coupon:{id}:issue<br/>SWR + single-flight)]
    RC -.LOAD.-> DB1[(MySQL coupon)]
    SVC -->|3. 원자적 발급 판정| LUA[[Redis Lua issue.lua<br/>stock / users / sold_out]]
    SVC -->|4. fire-and-forget 발행| K[(Kafka<br/>issuance.requested<br/>3 partitions)]
    SVC -->|5. 즉시 응답 id=null| C
    K --> W[IssuanceWorker x3]
    W --> TW[IssuanceTransactionalWriter]
    TW --> DB2[(MySQL issuance<br/>+ coupon.issued_quantity)]
    W -.3회 재시도 실패.-> DLT[(issuance.requested.DLT)]
    DLT --> DC[IssuanceDltLogConsumer]
    DC --> DB3[(MySQL issuance_dlt_log)]
    DB3 -.수동.-> RP[IssuanceDltReplayService] --> K
```

**성공 응답의 의미**: 200 응답은 "Redis에서 재고 1개를 예약했고 Kafka 발행을 *시도*했다"는 뜻이다. DB에 저장됐다는 보장은 아니다(응답 `id`가 항상 `null`인 이유).

---

## 2. 관련 파일 지도

| 계층 | 파일 | 역할 |
|---|---|---|
| Web | [CouponApi.java](../src/main/java/bkrc/chaptersofu/adapter/webapi/CouponApi.java) | 생성 / 다운로드 / 보유 조회 / 사용 엔드포인트 |
| Security | [WebSecurity.java](../src/main/java/bkrc/chaptersofu/adapter/security/WebSecurity.java) | 다운로드·`/my/**` 는 JWT 인증 필요 |
| Security | [InternalApiKeyFilter.java](../src/main/java/bkrc/chaptersofu/adapter/security/InternalApiKeyFilter.java) | `POST /v1/coupons`(생성)에 `X-Internal-Api-Key` 요구 |
| 포트(provided) | `CouponRegister`, `CouponFinder` | 유스케이스 인터페이스 |
| 유스케이스 | [CouponModifyService.java](../src/main/java/bkrc/chaptersofu/application/coupon/CouponModifyService.java) | `createCoupon`, `download`, `use` |
| 유스케이스 | [CouponQueryService.java](../src/main/java/bkrc/chaptersofu/application/coupon/CouponQueryService.java) | `getMine`, `getCoupon`(DB 직접) |
| 도메인 서비스 | [CouponService.java](../src/main/java/bkrc/chaptersofu/application/coupon/CouponService.java) | 캐시 경유 쿠폰 조회, Lua 결과 해석 |
| Redis | [CouponRedisRepository.java](../src/main/java/bkrc/chaptersofu/application/coupon/CouponRedisRepository.java) | SWR 캐시, `tryIssue`, `initStock` |
| Redis Lua | [issue.lua](../src/main/resources/redis/coupon/issue.lua) | 중복·재고 검사 + 차감 + 품절 플래그 |
| Redis Lua | [cache-single-flight-swr.lua](../src/main/resources/redis/coupon/cache-single-flight-swr.lua) | HIT / STALE_REFRESH / LOAD / WAIT 판정 |
| Redis Lua | [release-lock.lua](../src/main/resources/redis/coupon/release-lock.lua) | 토큰 비교 후 락 해제 |
| 품절 | [SoldOutState.java](../src/main/java/bkrc/chaptersofu/application/coupon/soldout/SoldOutState.java) | Caffeine + Redis 플래그 fast-path |
| 포트(required) | `IssuanceRequestPublisher`, `IssuanceRequested` | Kafka 발행 포트 / 메시지 |
| Kafka | [IssuanceRequestProducer.java](../src/main/java/bkrc/chaptersofu/adapter/messaging/kafka/IssuanceRequestProducer.java) | 발행 구현 (key = userId) |
| Kafka | [IssuanceWorker.java](../src/main/java/bkrc/chaptersofu/adapter/messaging/kafka/IssuanceWorker.java) | 리스너 (concurrency 3) |
| Kafka | [IssuanceWriter.java](../src/main/java/bkrc/chaptersofu/adapter/messaging/kafka/IssuanceWriter.java) | 유니크 위반 멱등 처리 |
| Kafka | [IssuanceTransactionalWriter.java](../src/main/java/bkrc/chaptersofu/adapter/messaging/kafka/IssuanceTransactionalWriter.java) | INSERT + issued_quantity 증가 (단일 트랜잭션) |
| Kafka | [KafkaConfig.java](../src/main/java/bkrc/chaptersofu/adapter/messaging/kafka/KafkaConfig.java), [KafkaErrorHandlerConfig.java](../src/main/java/bkrc/chaptersofu/adapter/messaging/kafka/KafkaErrorHandlerConfig.java), [KafkaTopicConfig.java](../src/main/java/bkrc/chaptersofu/adapter/messaging/kafka/KafkaTopicConfig.java) | 직렬화·재시도·DLT·토픽 |
| DLT | [IssuanceDltLogConsumer.java](../src/main/java/bkrc/chaptersofu/adapter/messaging/kafka/IssuanceDltLogConsumer.java), [IssuanceDltService.java](../src/main/java/bkrc/chaptersofu/application/coupon/dlt/IssuanceDltService.java), [IssuanceDltReplayService.java](../src/main/java/bkrc/chaptersofu/application/coupon/dlt/IssuanceDltReplayService.java) | DLT 기록 / 재발행 |
| 도메인 | `Coupon`, `Issuance`, `IssuanceStatus`, `IssuanceDltLog`, `IssuanceDltStatus` | 엔티티 |

---

## 3. 데이터 모델

### 3.1 `coupon` (쿠폰 정책)

| 컬럼 | 타입 | 설명 |
|---|---|---|
| `coupon_id` | BIGINT PK (IDENTITY) | |
| `name` | VARCHAR(80) NOT NULL | |
| `total_quantity` | INT NOT NULL | 총 발급 수량 (Redis stock 초기값) |
| `issued_quantity` | INT NOT NULL | **Kafka 워커가 저장할 때마다 +1** (Redis 차감과 별개, 지연 반영) |
| `validity_days` | INT NOT NULL | 발급 시점부터의 유효 일수 |
| `starts_at` | DATETIME NULL | 오픈 시각. `null` 이면 즉시 오픈 |
| `created_at` | DATETIME NOT NULL | |

도메인 규칙은 `isBookingOpen(now)` 하나뿐이다: `startsAt == null || now >= startsAt`. **종료 시각(마감) 개념은 없다.**

### 3.2 `issuance` (발급 내역 = 회원 보유 쿠폰)

| 컬럼 | 설명 |
|---|---|
| `id` PK (IDENTITY) | 사용 API의 `issuanceId` |
| `member_id`, `coupon_id` | **`uk_issuance_member_coupon` 유니크 제약** — DB 수준 중복 발급 최종 방어선 |
| `status` | `ISSUED` / `USED` / `EXPIRED` (인덱스 `idx_issuance_status`) |
| `issued_at`, `expires_at`, `used_at` | `issued_at` 은 API 서버가 결정한 시각(메시지에 실려 옴) |

과거 `member_coupon` 테이블은 제거되고 `issuance` 로 통합되었다.

### 3.3 `issuance_dlt_log`

| 컬럼 | 설명 |
|---|---|
| `message_key` | `topic:partition:offset` (인덱스만 있고 **유니크 아님**) |
| `payload` | 원본 메시지 바이트를 UTF-8 문자열로 저장 |
| `error_message` | `kafka_dlt-exception-message` 헤더 |
| `status` | `PENDING` → `REPLAYED` |

---

## 4. Redis 키 설계

| 키 | 타입 | 생성 시점 | TTL | 용도 |
|---|---|---|---|---|
| `coupon:{id}:stock` | String(정수) | `createCoupon` → `initStock` | **없음** | 남은 재고 |
| `coupon:{id}:users` | Set | `issue.lua` SADD | **없음** | 발급받은 회원 ID 집합 (중복 방지) |
| `coupon:{id}:sold_out` | String `"1"` | 마지막 1개 발급 시 | `coupon.sold-out.ttl-seconds` (기본 86400s) | 품절 플래그 |
| `coupon:reconcile:recent` | ZSET (member=couponId, score=최근 발급 ms) | 매 발급 시 ZADD | 없음 | 정합성 대사 sliding window 인덱스 (**현재 소비하는 코드 없음**) |
| `coupon:{id}:issue` | Hash (`value`, `fetchedAtMs`) | 캐시 LOAD 시 | `coupon.cache.ttl-ms` (기본 10s) | 쿠폰 정책(엔티티 JSON) 캐시 |
| `coupon:{id}:issue:lock` | String(토큰) | 캐시 LOAD/REFRESH 시 | 3s (하드코딩 `LOCK_TTL_MS`) | single-flight 락 |

> ⚠️ 이름 주의: `coupon:{id}:issue` 는 "발급"이 아니라 **쿠폰 정책 캐시** 키다.

---

## 5. 쿠폰 생성 흐름

`POST /v1/coupons` (헤더 `X-Internal-Api-Key` 필수)

```mermaid
sequenceDiagram
    participant Admin
    participant F as InternalApiKeyFilter
    participant API as CouponApi.create
    participant S as CouponModifyService.createCoupon (@Transactional)
    participant DB as MySQL
    participant R as Redis
    Admin->>F: POST /v1/coupons + X-Internal-Api-Key
    F->>F: MessageDigest.isEqual (상수시간 비교), 실패 시 401
    F->>API: 통과
    API->>S: createCoupon(request)
    S->>DB: INSERT coupon (IDENTITY → 즉시 실행되어 id 확보)
    S->>R: SET coupon:{id}:stock = totalQuantity
    S-->>DB: COMMIT
    API-->>Admin: 201 CouponResponse
```

세부 사항
- `CreateCouponRequest` 기본값: `totalQuantity=5000`, `validityDays=7` (래퍼 타입으로 생략과 0 구분).
- **입력 검증이 없다**: `totalQuantity` 음수/0, `name` null 모두 그대로 진행 (name null 은 DB NOT NULL 위반 → 500).
- Redis `SET` 이 **DB 커밋 전에** 실행된다 → 14장 참조.
- 기존 쿠폰의 재고를 재설정하거나 캐시를 무효화하는 API는 없다.

---

## 6. 쿠폰 다운로드(발급) 흐름 — 동기 구간

`POST /v1/coupons/{couponId}/download` (JWT 인증, `@AuthenticationPrincipal Long memberId`)

```mermaid
sequenceDiagram
    autonumber
    participant C as Client
    participant S as CouponModifyService.download
    participant SO as SoldOutState (Caffeine)
    participant CS as CouponService
    participant RR as CouponRedisRepository
    participant R as Redis
    participant K as Kafka
    C->>S: download(couponId, memberId)
    S->>SO: isSoldOut(couponId)
    alt Caffeine miss (1s 경과)
        SO->>R: EXISTS coupon:{id}:sold_out
    end
    SO-->>S: true → SoldOutException(EC7, 409)
    S->>CS: getCoupon(couponId)
    CS->>RR: getCouponOrLoad (SWR Lua)
    RR-->>CS: Coupon
    S->>S: coupon.isBookingOpen(LocalDateTime.now())<br/>false → NotStartedException(EC10)
    S->>CS: tryIssue(couponId, memberId)
    CS->>R: EVALSHA issue.lua
    R-->>CS: 1 / 0 / -1
    Note over CS: 0 → SoldOutException(EC7)<br/>-1 → AlreadyIssuedException(EC3)
    S->>S: expiresAt = now + validityDays
    S->>K: kafkaTemplate.send(...) — 결과 미대기
    S-->>C: 200 IssuanceResponse(id=null, status=ISSUED)
```

### 6.1 단계 ① 품절 fast-path — `SoldOutState`

- Caffeine `LoadingCache<Long, Boolean>`: `expireAfterWrite = fast-path-ttl-ms(기본 1000ms)`, 최대 1,000개 쿠폰.
- 미스 시 Redis `EXISTS coupon:{id}:sold_out` 1회. 결과(true/false 모두)를 1초간 로컬 캐시.
- 효과: 품절 이후 폭주하는 요청이 **서버당 쿠폰당 초당 1회**만 Redis에 닿고 나머지는 JVM 메모리에서 409로 끊긴다.
- 지표: `CacheMetrics.soldOutRedisExists`, `soldOutFastPathHits`.
- 한계: 품절 직후 최대 1초(TTL)간은 false가 캐시되어 Lua까지 내려간다. 이 경우에도 Lua가 0을 반환하므로 **정합성 문제는 없고 비용만** 든다.

### 6.2 단계 ② 쿠폰 정책 조회 — SWR + single-flight 캐시

`CouponService.getCoupon` → `CouponRedisRepository.getOrLoad` 가 [cache-single-flight-swr.lua](../src/main/resources/redis/coupon/cache-single-flight-swr.lua)를 최대 50회 반복 호출한다.

| Lua 결과 | 조건 | Java 동작 |
|---|---|---|
| `HIT` | 값 있음 & `now - fetchedAt < freshMs(500ms)` | 역직렬화 후 반환 |
| `HIT` | 값 stale & 락 획득 실패(다른 요청이 갱신 중) | stale 값 그대로 반환 |
| `STALE_REFRESH` | 값 stale & 락 획득 성공 | stale 값 즉시 반환 + `backgroundExecutor`(4스레드)에서 `fillCache` |
| `LOAD` | 값 없음 & 락 획득 성공 | 동기로 DB 조회 → Hash 저장 → TTL 설정 → 락 해제 |
| `WAIT` | 값 없음 & 락 획득 실패 | 20ms sleep 후 재시도 (최대 50회 ≈ 1초, 초과 시 `IllegalStateException` → 500) |

- 락 해제는 `release-lock.lua`로 **토큰이 일치할 때만 DEL** → TTL 만료 후 남의 락을 지우는 문제 방지.
- `fillCache` 는 `finally` 에서 락을 해제하므로 로더 예외에도 락이 남지 않는다.
- `simulated-load-latency-ms` 로 DB 지연을 인위적으로 주입할 수 있다(부하 실험용, 기본 0).
- 직렬화 대상은 `Coupon` **엔티티 전체**다(`issuedQuantity` 포함 — 다운로드 로직에서 쓰지 않으므로 stale 이어도 무해).

### 6.3 단계 ③ 오픈 시각 검사

`coupon.isBookingOpen(LocalDateTime.now())` — **시스템 기본 타임존**의 `now()` 를 사용한다(14장 R3 참조).

### 6.4 단계 ④ 원자적 발급 — `issue.lua`

```lua
-- KEYS: [1]stock, [2]users, [3]sold_out, [4]coupon:reconcile:recent
-- ARGV: [1]userId, [2]soldOutTtlSeconds, [3]issuedAtMs, [4]couponId
if SISMEMBER users userId == 1         then return -1 end   -- 중복
remaining = tonumber(GET stock or '0')
if remaining <= 0                      then return 0  end   -- 매진
DECR stock
SADD users userId
ZADD reconcile_index issuedAtMs couponId
if remaining == 1 then SET sold_out '1' EX ttl end           -- 마지막 1개
return 1
```

- Redis 단일 스레드에서 스크립트 전체가 원자적으로 실행되므로 **여러 API 서버가 동시에 호출해도 초과 발급/중복 발급이 불가능**하다.
- 검사 순서가 "중복 → 재고"이므로, 이미 받은 회원이 매진 후 다시 요청하면 Lua 단계에선 EC3 를 받는다(단, fast-path 가 먼저 막으면 EC7).
- 품절 플래그는 **정확히 마지막 1개를 가져간 요청**만 세팅한다. stock 키가 처음부터 0이거나 없으면 플래그가 영영 세팅되지 않는다.
- stock 키가 없으면 `GET` 이 nil → `'0'` → **매진으로 판정**된다(에러가 아님).
- `CouponService.tryIssue` 는 1/0/-1 외 값이면 `IllegalStateException("예상치 못한 Lua 결과")`.

### 6.5 단계 ⑤ Kafka 발행 (fire-and-forget)

```java
kafkaTemplate.send("issuance.requested", String.valueOf(userId), event);  // Future 무시
```

- 메시지: `IssuanceRequested{couponId, userId, issuedAt, expiresAt}` (시각은 API 서버가 확정).
- key = `userId` → 같은 회원의 요청은 같은 파티션 → 순서 보장.
- `send()` 의 반환 Future 를 보지 않으므로 **발행 실패가 호출자·로그 어디에도 드러나지 않는다**. 단, `send()` 자체가 동기 예외를 던지는 경우(메타데이터 조회 `max.block.ms` 초과, 직렬화 실패 등)는 500 으로 응답되지만 Redis 예약은 이미 끝난 상태다.

### 6.6 트랜잭션 설계 의도

`CouponModifyService` 에는 의도적으로 클래스 단위 `@Transactional` 이 없다. `download()` 는 DB를 쓰지 않는데 트랜잭션이 열리면 요청마다 Hikari 커넥션(풀 20개)을 점유해 대량 발급 시 풀 고갈·타임아웃이 났던 경험에서 나온 결정이다(코드 주석). 캐시 LOAD 시의 DB 조회는 `findById` 자체의 짧은 트랜잭션으로만 수행된다.

---

## 7. Kafka 비동기 저장 흐름

### 7.1 토픽 · 프로듀서 · 컨슈머 설정

| 항목 | 값 | 비고 |
|---|---|---|
| 토픽 | `issuance.requested` | partitions 3, replicas 1 |
| DLT | `issuance.requested.DLT` | partitions 3, replicas 1 |
| Producer `acks` | `"1"` | 리더만 기록하면 ack. `enable.idempotence` 미설정 → acks=1 이므로 **멱등 프로듀서 비활성** |
| Value 직렬화 | `JsonSerializer` (enhancedObjectMapper + ParameterNamesModule) | |
| Consumer group | `issuance-worker` | `auto.offset.reset=earliest` |
| Value 역직렬화 | `ErrorHandlingDeserializer(JsonDeserializer<IssuanceRequested>)` | `useTypeHeaders=false` → `__TypeId__` 무시하고 항상 `IssuanceRequested` 로 해석 (패키지 이동 이전 메시지 호환) |
| Listener | `@KafkaListener(concurrency = "3")` | 파티션 3 = 컨슈머 스레드 3 |
| 오류 처리 | `DefaultErrorHandler(DeadLetterPublishingRecoverer, FixedBackOff(1000ms, 3))` | 최초 1회 + 재시도 3회 후 DLT, **같은 파티션 번호**로 전송 |

### 7.2 워커 처리

```mermaid
flowchart TD
    A[IssuanceWorker.consume] --> B[IssuanceWriter.write]
    B --> C{insertAndIncrement<br/>@Transactional}
    C -->|existsByMemberIdAndCouponId = true| D[return - 이미 저장됨]
    C -->|false| E[INSERT issuance]
    E --> F[UPDATE coupon SET issued_quantity+1]
    F --> G[COMMIT]
    E -->|유니크 위반| H[DataIntegrityViolationException<br/>트랜잭션 롤백]
    H --> I{isAlreadyApplied?<br/>readOnly 트랜잭션}
    I -->|true| J[debug 로그 후 정상 종료 - 멱등]
    I -->|false| K[예외 재던짐 → 재시도/DLT]
```

포인트
- **2단 멱등성**: ① 사전 `exists` 조회 ② 동시 경합으로 둘 다 통과해도 유니크 제약 위반 → 별도 트랜잭션에서 재확인 후 무시.
- `Issuance` 가 IDENTITY 전략이라 `save()` 시점에 즉시 INSERT 가 실행된다 → 유니크 위반 예외가 `insertAndIncrement` 내부에서 발생하고 트랜잭션이 롤백되므로 **`issued_quantity` 는 증가하지 않는다**(카운트 정합 유지).
- `IssuanceWriter` 와 `IssuanceTransactionalWriter` 를 분리한 이유: 같은 클래스 내부 호출이면 `@Transactional` 프록시가 적용되지 않고, 롤백된 트랜잭션 밖에서 재확인 쿼리를 돌려야 하기 때문.
- `issued_quantity` 증가는 단일 `coupon` 행에 대한 UPDATE 이므로 컨슈머 3개가 같은 행 락을 놓고 경합한다(현재 동시성 3에서는 수용 가능).

---

## 8. 실패 처리: 재시도 · DLT · 재발행

### 8.1 DLT 기록

- `IssuanceDltLogConsumer` (group `issuance-dlt-log`, 값은 `byte[]` 그대로 → 역직렬화 실패 메시지도 기록 가능).
- `IssuanceDltService.record`: `messageKey = topic:partition:offset` 으로 `existsByMessageKey` 확인 후 `PENDING` 으로 저장.
- DLT 리스너 자체의 오류 처리: `FixedBackOff(5000ms, UNLIMITED)` → DB 장애 시 **무한 재시도하며 해당 파티션이 멈춘다**(유실보다는 정지를 택함).

### 8.2 재발행 — `IssuanceDltReplayService.replay(ids)`

1. id 중복 제거, 1~100개 제한.
2. `SELECT ... FOR UPDATE` 로 로그 잠금, `receivedAt` 순 정렬, 누락 id 있으면 예외.
3. 모두 `PENDING` 인지 확인 → payload 를 `IssuanceRequested` 로 역직렬화(실패 시 `IllegalStateException` → 전체 롤백).
4. 하나씩 `publishAndWait`(최대 10s 대기) 후 `REPLAYED` 로 변경.

> ⚠️ **이 서비스를 호출하는 API/배치가 없다** (README 에도 "호출용 API는 추가 예정"). 현재는 운영자가 재처리할 수단이 없다.

---

## 9. 보유 쿠폰 조회 · 사용 흐름

### 9.1 `GET /v1/coupons/my`
- `issuanceRepository.findByMemberIdOrderByIssuedAtDesc(memberId)` → 각 건마다 `couponFinder.getCoupon()` (**DB 직접 조회, 캐시 미사용, N+1**).
- 발급이 비동기이므로 다운로드 직후에는 목록에 없을 수 있다.

### 9.2 `POST /v1/coupons/my/{issuanceId}/use` (`@Transactional`)
1. `findById` → 없으면 `IssuanceNotFoundException`(EC4, 404).
2. 소유자 불일치 → `NotOwnerException` — **의도적으로 EC4/404** 로 응답해 타인 ID 존재 여부를 숨김.
3. 상태 `USED` → EC5, `EXPIRED` → EC6.
4. `LocalDateTime.now(couponClock)`(Asia/Seoul) 기준 `now >= expiresAt` 이면 EC6.
5. `markUsed(now)` → dirty checking 으로 커밋 시 UPDATE, `AfterCommitExecutor` 로 커밋 후 `COUPON_USED` 로그.

- 동시 사용 요청은 둘 다 통과할 수 있다(`@Version` 없음, 코드 주석에서도 인지).
- `EXPIRED` 상태로 바꾸는 배치는 **존재하지 않는다** → 실질적으로 시각 비교(4번)만 만료를 판정.

---

## 10. 에러 코드 매핑

| 상황 | 예외 | ErrorCode | HTTP |
|---|---|---|---|
| fast-path 품절 | `SoldOutException(couponId)` | EC7 | 409 |
| Lua 결과 0 (재고 없음 / stock 키 없음) | `SoldOutException()` | EC7 | 409 |
| Lua 결과 -1 (이미 발급) | `AlreadyIssuedException()` | EC3 | 409 |
| 오픈 전 | `NotStartedException()` | EC10 | 409 |
| **쿠폰 미존재 (다운로드)** | `IllegalArgumentException` (CouponService) | **ECM0** | **500** |
| 캐시 WAIT 1초 초과 | `IllegalStateException` | ECM0 | 500 |
| 캐시 (역)직렬화 실패 | `CouponException(SERVER_ERROR)` | ECM0 | 500 |
| 사용: 내역 없음 / 타인 소유 | `IssuanceNotFoundException` / `NotOwnerException` | EC4 | 404 |
| 사용: 이미 사용 | `AlreadyUsedException` | EC5 | 409 |
| 사용: 만료 | `ExpiredException` | EC6 | 409 |
| 생성: API 키 불일치 | (필터) | – | 401 |

`BusinessException` 은 `ApiControllerAdvice` 에서 WARN 로그 + `ProblemDetail{errorCode, timestamp, exception}` 으로, 그 외는 ERROR 로그 + ECM0/500 으로 변환된다.

미사용 코드: `COUPON_NOT_DOWNLOADABLE(EC2)`, `CouponRepository.findByIdForUpdate`, `EventType.COUPON_ISSUED`(Outbox 시절 잔재).

---

## 11. 설정값 정리

`application.yml` → `coupon.*`

| 키 | 기본값 | 바인딩 | 의미 |
|---|---|---|---|
| `cache.ttl-ms` | 10000 | ✅ `CouponCacheProperties` | 정책 캐시 Hash TTL |
| `cache.fresh-ms` | 500 | ✅ | SWR fresh window |
| `cache.simulated-load-latency-ms` | 0 | ✅ | 로더 인위 지연 |
| `cache.ttl` / `ttl-jitter` / `negative-ttl` / `lock-ttl` / `lock-wait` | 1h / 20s / 10s / 3s / 1s | ❌ **어디에도 바인딩되지 않음** | 과거 구현 잔재. 주석("1시간 캐시")과 실제 동작(10초)이 다름 |
| `sold-out.ttl-seconds` | 86400 | ✅ `SoldOutProperties` | Redis 품절 플래그 TTL |
| `sold-out.fast-path-ttl-ms` | 1000 | ✅ | Caffeine TTL |
| `reconcile.interval-ms` / `grace-period-ms` | 60000 / 10000 | ❌ **사용하는 코드 없음** | 대사 배치용 예정 설정 |

하드코딩: `MAX_RETRIES=50`, `WAIT_BACKOFF_MS=20`, `LOCK_TTL_MS=3000`, SWR 스레드풀 4, Kafka 재시도 1s×3, DLT 리스너 5s×무한, replay 최대 100건/10s 타임아웃.

---

## 12. 정합성 보장 분석 (어디서 무엇이 막히는가)

| 위협 | 1차 방어 | 2차 방어 | 평가 |
|---|---|---|---|
| 초과 발급 (재고 이상) | `issue.lua` 원자적 GET/DECR | 없음 (DB 에 재고 상한 검사 없음) | Redis 가 정상인 한 **안전** |
| 동일 회원 중복 발급 | `issue.lua` SISMEMBER | `uk_issuance_member_coupon` + 멱등 Writer | **안전** (이중 방어) |
| Kafka 중복 전달 (at-least-once) | `existsBy` 사전 확인 | 유니크 제약 + 재확인 | **안전** |
| 발행 유실 (Redis 예약 O, DB X) | 없음 | 없음 (대사 배치 미구현) | ❌ **미보장** |
| 컨슈머 처리 실패 | 재시도 3회 | DLT → DB 기록 | 기록은 됨, **재처리 수단 없음** |
| `issued_quantity` vs 실제 `issuance` 건수 | 같은 트랜잭션 | – | 안전 |
| Redis 재고 vs DB 발급 수 | – | – | 발행 유실 시 영구 불일치 (Redis 가 더 많이 차감) |

결론: **"초과·중복은 절대 안 된다"는 강한 보장은 달성**했고, **"발급된 건 반드시 DB 에 남는다"(유실 0)는 아직 보장되지 않는다.** 유실 방향의 오류는 "재고가 덜 나간다"(손님은 성공 응답을 받았는데 쿠폰이 없음)는 형태로 나타난다.

---

## 13. 장애 시나리오별 동작

| 시나리오 | 결과 |
|---|---|
| Redis 다운 | `SoldOutState` 로더 / 캐시 Lua / `issue.lua` 에서 연결 예외 → 500. 발급 전면 중단(안전한 실패). |
| Redis 재시작으로 데이터 유실(비영속) | `stock` 키 없음 → 모든 요청이 **EC7 매진**으로 응답, 원인 파악이 어렵다. `users` Set 도 사라져 복구 후 재고를 다시 넣으면 기존 수령자가 Redis 단에서 다시 통과 → DB 유니크 제약이 최종 차단(그러나 Redis 재고는 소모됨). |
| Kafka 브로커 다운 | `send()` 가 메타데이터 대기(`max.block.ms`, 기본 60s)로 **요청 스레드가 블로킹**될 수 있음 → 이미 Redis 는 차감됨 → 타임아웃/500 응답이지만 재고 소모 + 회원은 `users` 에 등록되어 재시도 시 EC3. 버퍼 적재 후 비동기 실패 시에는 200 응답 + 조용한 유실. |
| Kafka 리더 장애 (acks=1) | ack 받은 메시지가 팔로워 복제 전이면 유실 가능 (replicas=1 이면 브로커 디스크 장애 시 유실). |
| MySQL 다운 | 다운로드: 캐시 HIT 중이면 **계속 성공 응답**, 메시지는 컨슈머에서 3회 재시도 후 DLT 로 이동, DLT 기록도 DB 라 무한 재시도로 정지. 복구 후 DLT 로그가 쌓이지만 재처리 API 없음. |
| 캐시 미스 폭주 (stampede) | single-flight 로 DB 1회만 조회, 나머지 WAIT(최대 1s). DB 가 1초 넘게 느리면 대기자 전원 500. |
| 존재하지 않는 couponId 반복 호출 | 매 요청 LOAD → DB 조회 → 예외(500). 네거티브 캐시 없음 → DB 부하 공격 경로. |

---

## 14. 발견된 문제점 · 리스크

심각도: 🔴 높음 / 🟠 중간 / 🟡 낮음

### 🔴 R1. Kafka 발행 실패 시 발급 유실 + 감지 불가
[CouponModifyService.java:74](../src/main/java/bkrc/chaptersofu/application/coupon/CouponModifyService.java:74), [IssuanceRequestProducer.java:25](../src/main/java/bkrc/chaptersofu/adapter/messaging/kafka/IssuanceRequestProducer.java:25)
- Redis 차감 후 `send()` Future 를 무시한다. 실패해도 로그·메트릭이 없다.
- `issue.lua` 가 `coupon:reconcile:recent` 에 발급 시각을 기록하고 `coupon.reconcile.*` 설정도 있지만 **대사 배치가 구현되어 있지 않아** 유실을 사후에 찾지도 복구하지도 못한다.
- `acks=1` + 멱등 프로듀서 비활성 + replicas=1 도 유실 가능성을 키운다.

### 🔴 R2. 존재하지 않는 쿠폰 다운로드가 500 으로 응답
[CouponService.java:26](../src/main/java/bkrc/chaptersofu/application/coupon/CouponService.java:26)
- `IllegalArgumentException` 을 던져 `ApiControllerAdvice` 에서 ECM0/500 + ERROR 로그로 처리된다. Swagger 문서(404 EC1)와 불일치하며, 네거티브 캐시가 없어 매 요청 DB 를 친다.

### 🟠 R3. 다운로드와 사용의 기준 시각(타임존) 불일치
[CouponModifyService.java:67](../src/main/java/bkrc/chaptersofu/application/coupon/CouponModifyService.java:67) vs [CouponModifyService.java:122](../src/main/java/bkrc/chaptersofu/application/coupon/CouponModifyService.java:122)
- `download()` 는 `LocalDateTime.now()`(JVM 기본 타임존), `use()` 는 `LocalDateTime.now(couponClock)`(Asia/Seoul).
- 앱 컨테이너에 `TZ` 설정이 없어(docker-compose 의 TZ 는 n8n 쪽 주석) JVM 이 UTC 라면: 오픈 시각 판정이 9시간 늦어지고, `issuedAt/expiresAt` 이 UTC 로 저장된 뒤 KST 로 만료 비교되어 **유효기간이 9시간 짧아진다**.

### 🟠 R4. Redis 재고 초기화가 DB 커밋 전에 실행
[CouponModifyService.java:55](../src/main/java/bkrc/chaptersofu/application/coupon/CouponModifyService.java:55)
- 커밋 실패 시 존재하지 않는 쿠폰 id 의 stock 키가 남는다(실해는 적음). 반대로 Redis SET 실패 시 DB 도 롤백되어 일관적이긴 하다. 커밋 후 실행(`AfterCommitExecutor`)이 의도에 더 맞다.
- stock/users 키에 TTL 이 없고, 키가 사라지면 "매진"으로 조용히 위장된다(13장).

### 🟠 R5. DLT 재처리 진입점 부재 및 replay 설계 문제
[IssuanceDltReplayService.java](../src/main/java/bkrc/chaptersofu/application/coupon/dlt/IssuanceDltReplayService.java)
- 호출부가 없다.
- DB 비관적 락을 잡은 채 최대 100건 × 10초 Kafka 동기 발행 → 긴 트랜잭션.
- 중간 실패 시 이미 발행된 메시지는 남고 상태는 전부 롤백되어 재실행 시 중복 발행(컨슈머 멱등이라 데이터는 안전).
- 역직렬화 실패로 DLT 에 간 메시지는 replay 도 실패 → 배치 전체가 막힌다(건별 스킵 없음).
- 파일 상단 주석("application 계층이 adapter 를 직접 참조")은 포트 도입 후 사실이 아니다.

### 🟠 R6. Redis Cluster 비호환
[CouponRedisRepository.java:151-156](../src/main/java/bkrc/chaptersofu/application/coupon/CouponRedisRepository.java:151)
- `issue.lua` 가 `coupon:{id}:*` 키와 전역 키 `coupon:reconcile:recent` 를 함께 사용한다. 해시태그가 없어 Cluster 로 전환하면 `CROSSSLOT` 오류가 난다.

### 🟡 R7. 미사용/오해 소지 설정
- `coupon.cache.ttl(1h)` 등 5개 키와 그 주석은 실제 동작(10s/500ms)과 다르다. `coupon.reconcile.*` 는 사용처가 없다.

### 🟡 R8. 기타
- `SoldOutException()`/`AlreadyIssuedException()` 을 인자 없이 생성해 Lua 경로 로그에 couponId/userId 가 남지 않는다 ([CouponService.java:46-49](../src/main/java/bkrc/chaptersofu/application/coupon/CouponService.java:46)).
- 품절 플래그는 마지막 1개를 가져간 요청만 세팅 → stock 이 0으로 생성됐거나 키가 없으면 fast-path 가 영원히 동작하지 않는다.
- `GET /v1/coupons/my` N+1, `use()` 동시 사용 경쟁(낙관적 락 없음), `EXPIRED` 전환 배치 없음.
- `CreateCouponRequest` 입력 검증 없음.
- `CouponRepository.incrementIssuedQuantity` JPQL 이 `c.id` 를 사용(필드명은 `couponId`) — Hibernate 6 의 식별자 별칭 `id` 로 동작하지만 가독성상 `c.couponId` 가 명확.
- SWR 백그라운드 스레드풀의 큐가 무제한(`newFixedThreadPool`) — 락이 있어 쿠폰당 동시 1건이라 실위험은 낮음.

---

## 15. 개선 제안 (우선순위순)

1. **발행 실패 보상 (R1)**
   - `send().whenComplete` 에서 실패 시 ERROR 로그 + 메트릭 + Redis 보상(`INCR stock`, `SREM users`) 또는 보상 큐 적재.
   - 근본책: `reconcile` 설정과 `coupon:reconcile:recent` ZSET 을 활용한 **대사 배치** 구현 — window 내 쿠폰별로 Redis `users` 와 DB `issuance.member_id` 를 비교해 누락분을 재발행. (`findMemberIdsByCouponId` 쿼리가 이미 준비되어 있음)
   - 프로듀서: `acks=all`, `enable.idempotence=true`, 운영 토픽 `replicas≥3`, `min.insync.replicas=2`; `max.block.ms` 를 짧게.
2. **에러 응답 정정 (R2)**: `CouponException(ErrorCode.COUPON_NOT_FOUND)` 로 교체 + 짧은 네거티브 캐시(설정의 `negative-ttl` 활용).
3. **시각 기준 통일 (R3)**: `download()` 도 `LocalDateTime.now(couponClock)` 사용, 컨테이너 `TZ`/`-Duser.timezone` 명시.
4. **재고 초기화 커밋 후 실행 (R4)** + 재고 키 부재 시 매진이 아닌 별도 결과(-2 등)로 구분해 알람.
5. **DLT 운영 API (R5)**: 내부 API 키로 보호된 조회/재처리 엔드포인트, 건별 실패 허용, 트랜잭션 밖에서 발행 후 상태 갱신.
6. **해시태그 키 (R6)**: `coupon:{123}:stock` 형태로 슬롯을 고정하고, 대사 인덱스는 Lua 밖(또는 쿠폰별 키)으로 분리.
7. **설정 정리 (R7)** 및 R8 항목들(예외에 식별자 포함, 입력 검증, `@Version`, 만료 배치, `/my` 일괄 조회).
