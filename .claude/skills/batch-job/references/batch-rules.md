# 배치 세부 규칙 (bkrc-v3)

SKILL.md 체크리스트로 판단이 애매할 때 읽는다. 규칙이 딱 맞지 않으면 적힌 이유로 판단한다.

## 목차
1. 형태 고르기
2. Reader
3. Processor
4. Writer
5. Tasklet
6. Job·Step 설정
7. 스케줄과 중복 실행
8. 알림과 로그
9. 테스트
10. 하지 말 것

## 1. 형태 고르기

| 상황 | 형태 |
|---|---|
| 수백 건 이상을 읽고·가공하고·저장, 중간 실패 시 일부만 skip | Chunk Step (Reader/Processor/Writer) |
| 한 번의 조회·계산·캐시 갱신 | Tasklet Step |
| 몇 줄 정리·재시도처럼 진행 상태 기록이 필요 없는 짧은 작업 | `@Scheduled` + `@SchedulerLock`만 (`OutboxRecoveryScheduler`) |

Spring Batch는 실행 이력(`BATCH_*` 테이블)과 Step별 건수를 남겨 주므로, 결과를 추적해야 하면 Batch를 쓴다.

## 2. Reader

- `@Component @StepScope @RequiredArgsConstructor`, `implements ItemReader<T>`.
- 상태 필드(`page = 1`, `Queue buffer`, `Set seen`)는 필드 초기화로 둔다. `@StepScope`라 Step 실행마다 새 인스턴스가 만들어져 초기값에서 시작한다.
- 구조: `while (buffer.isEmpty()) { 페이지 조회 → 비었으면 return null → 중복 페이지면 return null → 새 항목만 buffer에 → page++ } return buffer.poll();`
- 외부 데이터는 application 포트(`BkrcFinder`)로 읽는다. 외부 클라이언트(`Yes24Client`)를 직접 주입하지 않는다.
- 페이지 크기는 상수(`BookConstants.ITEM_LIST_PAGE`)로 두고 chunk 크기와 맞춘다. 한 chunk가 한 번의 API 호출과 대응해 추적이 쉽다.
- DB에서 대량으로 읽으면 `findAll()` 대신 페이징 조회(`JpaPagingItemReader` 또는 `Pageable` 조회)를 쓴다. 전체를 메모리에 올리면 OOM 위험이 있다.

## 3. Processor

- `ItemProcessor<I, O>`. `null`을 반환하면 그 항목은 Writer로 가지 않고 `filterCount`로 집계된다(알림에 표시됨).
- 실행 단위 캐시(이미 등록된 키, 허용 카테고리)가 필요하면 `ItemStream`을 함께 구현하고 `open(ExecutionContext)`에서 한 번 적재한다. 항목마다 DB를 조회하지 않기 위해서다. `@StepScope` 프록시는 CGLIB라 `ItemStream`이 유지되어 `open()`이 자동 호출된다.
- 외부 API로 상세를 보강하면 항목당 호출이 생긴다. 호출 한도(429)와 실행 시간을 계산해 설계 설명에 적는다.

## 4. Writer

- `ItemWriter<T>`의 `write(Chunk<? extends T> chunk)`. 빈 chunk면 로그만 남기고 반환한다.
- 재실행·중복 수집에 대비해 자연키로 기존 행을 찾아 ID를 승계한 뒤 `saveAll`한다(`BookItemWriter`의 `findByMallNameAndItemId` + `restoreBookId`). 엔티티에 ID 승계 메서드가 없으면 domain에 의도가 드러나는 이름으로 추가한다(setter 금지).
- 항목마다 `findBy...`를 호출하면 chunk 크기만큼 쿼리가 나간다. 수백 건 이상이면 키 목록으로 한 번에 조회(`findAllBy...In`)하도록 바꾼다.
- 유니크 제약을 함께 두면 동시 실행·로직 실수에도 중복이 DB에서 막힌다.

## 5. Tasklet

- `implements Tasklet`, `execute()`에서 작업 후 `RepeatStatus.FINISHED`.
- 처리 건수를 `log.info("[Batch] ... count={}", n)`로 남긴다. Tasklet은 read/write 건수가 0으로 집계되므로 로그가 유일한 결과 기록이다. 필요하면 `contribution.incrementWriteCount(n)`으로 알림 건수에 반영한다.
- 상태 필드가 없으면 싱글톤(`@StepScope` 없이)이어도 된다.

## 6. Job·Step 설정

- `adapter/config/XxxBatchConfig.java`, `@Configuration @RequiredArgsConstructor`, `JobRepository`, `PlatformTransactionManager` 주입.
- Job: `new JobBuilder("fooJob", jobRepository).listener(batchJobReportListener).start(step1).next(step2).build()`.
- Chunk Step: `new StepBuilder("fooFetchStep", jobRepository).<I, O>chunk(size, transactionManager).reader().processor().writer().faultTolerant().skip(Exception.class).skipLimit(50).build()`.
  - 가능하면 `skip(Exception.class)` 대신 skip할 예외를 좁힌다(`FooClientException`, 검증 예외). 넓게 잡으면 설정 오류도 skip되어 "성공인데 0건"이 된다.
  - 일시 오류는 `.retry(FooClientException.class).retryLimit(2)`로 재시도할 수 있다.
- Step·Job 이름은 전역에서 유일해야 한다. `BATCH_*` 메타 테이블에 이름으로 기록된다.
- `@StepScope` 빈을 Step에 주입할 때 Config 필드로 받아도 프록시가 주입되므로 문제없다.

## 7. 스케줄과 중복 실행

- 실행 메서드는 `adapter/batch/BatchService.java`에 추가하거나, Job이 늘면 `FooBatchScheduler`로 분리한다.
- `@Scheduled(cron = "0 30 3 * * *", zone = "Asia/Seoul")`. 외부 API 호출이 많은 Job은 다른 Job·트래픽 피크와 겹치지 않는 시간으로 고른다.
- `JobParameters`: `addLocalDate("date", LocalDate.now())` + `addLong("time", System.currentTimeMillis())`.
- `@SchedulerLock(name = "fooJobScheduler", lockAtMostFor = "PT30M", lockAtLeastFor = "PT1M")`. 인스턴스 간 시계 차이로 두 번 실행되는 것을 `lockAtLeastFor`가 막는다. 락은 Redis(`ShedLockConfig`)에 저장되므로 Redis 장애 시 실행이 건너뛰어질 수 있음을 보고에 적는다.
- Job을 주입할 때 여러 Job이 있으면 `@Qualifier("fooJob") Job fooJob` 또는 필드명을 빈 이름과 같게 한다.
- `spring.batch.job.enabled: false`라 기동 시 자동 실행되지 않는다. 바꾸지 않는다.

## 8. 알림과 로그

- 새 Job에도 `BatchJobReportListener`를 등록하면 Step별 건수·실패 원인이 Slack으로 간다. 리스너·`SlackBatchNotifier`는 수정하지 않는다.
- 로그 접두어는 `[Batch]`. chunk 저장 완료, 캐시 갱신 완료 같은 진행 로그를 `info`로 남긴다.
- 예외 메시지에 API 키나 URL 쿼리가 섞이지 않게 한다. 리스너가 쿼리 문자열을 지우지만 로그 파일에는 그대로 남는다.

## 9. 테스트

- `@StepScope` 빈은 프록시라 컨텍스트에서 꺼내면 Step 밖에서 쓸 수 없다. 단위 테스트에서 `new FooItemReader(mock(FooFinder.class))`로 만든다.
- Reader: 첫 페이지 항목 반환, 빈 목록이면 `null`, 이미 본 항목만 있는 페이지면 `null`, 새 인스턴스는 1페이지부터 읽기.
- Processor: 필터 대상이면 `null`, 통과하면 보강된 값. `open(new ExecutionContext())`을 먼저 호출한다.
- Writer: 기존 행이 있으면 ID 승계, 없으면 신규, 빈 chunk는 저장 호출 없음(`new Chunk<>(List.of(...))`).
- 전체 Job 실행 테스트(`JobLauncherTestUtils`)는 필요할 때만 추가한다. 테스트 프로필은 H2이고 Redis·RabbitMQ가 목이라 외부 의존 Step은 목으로 바꿔야 한다.
- 메서드 이름은 한국어 snake, 의도는 한국어 주석.

## 10. 하지 말 것

- 상태 필드가 있는 Reader/Processor를 싱글톤으로 두기
- Reader에서 "데이터 끝"을 예외로 알리기
- `JobParameters`를 날짜만으로 구성하기 (같은 날 재실행 불가)
- 다중 인스턴스 환경에서 락 없이 `@Scheduled`로 Job 실행하기
- `spring.batch.job.enabled`를 true로 바꾸기
- 알림 리스너 없이 Job 만들기
