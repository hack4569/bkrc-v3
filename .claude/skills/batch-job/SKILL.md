---
name: batch-job
description: bkrc-v3에 Spring Batch Job·Step(Reader/Processor/Writer, Tasklet)이나 @Scheduled 정기 작업을 추가·수정할 때 사용한다. 기존 bookRecommendJob(BookBatchConfig, BookItemReader/Processor/Writer, RefreshCacheTasklet, BatchJobReportListener, BatchService) 구조와 그때 겪은 문제(@StepScope 상태 초기화, 404 끝 페이지, skip 한도, Slack 결과 알림, 다중 인스턴스 중복 실행)를 반영해 만든다. "매일 OO 수집", "정기적으로 OO 정리/집계", "배치 추가", "스케줄러로 돌려줘", "새벽에 캐시 갱신", "Step 추가"처럼 주기적·대량 처리 요청이면 반드시 사용한다.
---

# bkrc-v3 배치 Job / 스케줄 작업

배치는 실패해도 사용자 화면에서 바로 드러나지 않아 문제를 늦게 발견한다. 이 저장소에서도 "0건으로 COMPLETED"(싱글톤 Reader의 상태 잔존), "마지막 페이지 404로 skip 한도 초과" 문제가 실제로 있었다. 이 문서는 그 경험을 규칙으로 정리한다.

기준 파일을 읽고 따르며, 다르면 **기준 파일을 따르고** 차이를 알린다.

## 1. 시작 전에 확정할 입력

| 항목 | 기본값 |
|---|---|
| 작업 내용 (무엇을 읽어 어떻게 가공해 어디에 쓰나) | 필수 |
| 실행 주기 (cron, 시간대) | 필수. 시간대는 `Asia/Seoul` |
| 형태 | 읽기·쓰기가 반복되는 대량 처리면 Chunk Step, 한 번에 끝나는 작업이면 Tasklet, DB 몇 줄 정리 수준이면 `@Scheduled` + ShedLock만 |
| 기존 Job에 Step으로 붙일지, 새 Job인지 | 같은 데이터 흐름의 후속 작업이면 기존 Job의 `.next()` |
| chunk 크기 / skip 한도 | 외부 API 페이지 크기와 동일 / 50 |
| 재실행 시 중복 저장 방지 키 | 필수 (예: `mallName + itemId`) |
| 결과 알림 | 새 Job도 `BatchJobReportListener`로 Slack 알림 |

## 2. 기준 파일 (작성 전에 반드시 읽는다)

경로는 `src/main/java/bkrc/chaptersofu/` 기준이다.

| 만들 것 | 기준 파일 | 따를 점 |
|---|---|---|
| Job·Step 정의 | `adapter/config/BookBatchConfig.java` | `JobBuilder`/`StepBuilder`, `.listener(batchJobReportListener)`, `faultTolerant().skip().skipLimit()` |
| Reader | `adapter/batch/BookItemReader.java` | `@StepScope`, 페이지 버퍼, 빈 목록이면 `null`로 종료, 중복 페이지 감지 |
| Processor | `adapter/batch/BookItemProcessor.java` | `@StepScope` + `ItemStream.open()`에서 실행 단위 캐시 적재, `null` 반환은 필터 |
| Writer | `adapter/batch/BookItemWriter.java` | 자연키로 기존 행 ID 승계 후 `saveAll` (upsert) |
| Tasklet | `adapter/batch/RefreshCacheTasklet.java` | `RepeatStatus.FINISHED`, 결과 건수 로그 |
| 결과 알림 | `adapter/batch/BatchJobReportListener.java` + 포트 `application/required/notification/BatchNotifier.java` | 수정 없이 Job에 등록만 |
| 실행 | `adapter/batch/BatchService.java` | `@Scheduled(cron, zone)`, `JobParameters`에 date + time |
| 중복 실행 방지 | `application/required/outbox/OutboxRecoveryScheduler.java`, `adapter/config/ShedLockConfig.java` | `@SchedulerLock(name, lockAtMostFor)` |
| 테스트 | `src/test/.../adapter/batch/BatchJobReportListenerTest.java`, `DiverseBookOrdererTest.java` | 스프링 없이 `new`로 생성해 단위 테스트 |

**따라 하지 말 것**: `BatchService`의 주석 처리된 `isJobRunning` 코드, Job 빈 이름(`bookRecommendJob`)과 다른 필드 이름(`aladinRecommendJob`)으로 주입하는 방식. Job이 둘 이상이 되면 타입 주입이 모호해져 기동이 실패하므로 새 코드는 `@Qualifier("jobName")` 또는 빈 이름과 같은 필드명을 쓴다.

## 3. 생성·수정할 파일 (Job `fooJob` 예시)

```
adapter/config/FooBatchConfig.java          Job·Step 빈 (기존 Job에 Step만 추가하면 BookBatchConfig 수정)
adapter/batch/FooItemReader.java            @StepScope
adapter/batch/FooItemProcessor.java         (가공·필터가 있을 때)
adapter/batch/FooItemWriter.java
adapter/batch/FooTasklet.java               (Tasklet 형태일 때)
adapter/batch/BatchService.java             스케줄 메서드 추가 (수정) 또는 새 FooBatchScheduler
src/main/resources/application.yml          cron·chunk 등 조정 가능한 값 (선택)
테스트: Reader 종료 조건, Processor 필터 규칙, Writer upsert, (Tasklet) 결과
```

배치 클래스는 adapter 계층이다. 데이터 접근은 application의 포트(`BkrcFinder` 등)나 Repository를 통해서만 하고, 업무 규칙은 domain/application에 둔다. Reader/Writer에 비즈니스 판단을 넣으면 API 경로에서 재사용할 수 없다.

## 4. 작업 순서

1. 1절 입력을 확정하고, AGENTS.md 규칙대로 **구현 전에 설계와 장단점**(Chunk vs Tasklet, 재실행 안전성, 실행 시간 예상)을 설명한다.
2. 2절 기준 파일과 `references/batch-rules.md`를 읽는다.
3. 순서: Reader → Processor → Writer/Tasklet → Config(Job·Step) → 스케줄러 → 테스트.
4. 새 코드에 목적·이유·주의점을 설명하는 **한국어 주석**을 단다. 특히 `@StepScope`를 쓴 이유와 종료 조건은 반드시 적는다.
5. 테스트 실행: `./gradlew test --tests "bkrc.chaptersofu.adapter.batch.*"`. 새 Job·스케줄러 빈 때문에 컨텍스트가 깨지지 않는지 `./gradlew test --tests "bkrc.chaptersofu.application.member.provided.*"`처럼 `@CommonApiTest` 테스트 하나를 함께 돌려 확인한다.
6. 5절 체크리스트 확인 후 6절 형식으로 보고한다.

## 5. 완료 체크리스트

- [ ] 실행 중 바뀌는 필드(page, buffer, 캐시 Set)를 가진 Reader/Processor/Writer에 `@StepScope`를 붙였다. 싱글톤이면 다음 날 실행에 상태가 남아 0건으로 COMPLETED 된다.
- [ ] Reader는 더 읽을 데이터가 없으면 `null`을 반환한다. 외부 API의 "마지막 페이지 초과" 응답이 예외가 아니라 빈 목록으로 오는지 클라이언트 쪽에서 확인했다(external-api-client skill 3절).
- [ ] 같은 페이지가 반복되는 무한 루프 방지 조건이 있다(중복 페이지 감지 또는 최대 페이지).
- [ ] Writer는 재실행해도 중복 행이 생기지 않는다(자연키 upsert 또는 유니크 제약).
- [ ] `skip(Exception.class)`를 쓴다면 `skipLimit`이 있고, skip 사유가 로그로 남는다. 설정 오류 같은 치명적 예외까지 skip해 "성공"으로 끝나지 않는지 확인했다.
- [ ] Job에 `.listener(batchJobReportListener)`를 등록했다. 결과 알림이 없으면 실패를 모른다.
- [ ] `JobParameters`에 실행마다 달라지는 값(`time`)이 있다. 없으면 같은 파라미터로 재실행할 때 `JobInstanceAlreadyCompleteException`이 난다.
- [ ] 다중 인스턴스에서 동시에 실행되지 않는다. `@Scheduled` 메서드에 `@SchedulerLock(name = "...", lockAtMostFor = "...")`를 달고, `lockAtMostFor`는 예상 최대 실행 시간보다 길게 잡았다.
- [ ] cron에 `zone = "Asia/Seoul"`이 있다. 컨테이너 기본 시간대는 UTC다.
- [ ] 테스트: `@StepScope` 빈은 프록시라 단위 테스트에서 `new`로 생성한다. Reader 종료(빈 목록 → null), 중복 페이지 종료, Processor 필터(null 반환), Writer upsert를 검증했다.

## 6. 완료 보고 형식

1. Job 구조 (`fooJob: fooFetchStep(chunk=50, skipLimit=50) → fooCacheStep(tasklet)`)
2. 실행 주기와 중복 실행 방지 방식
3. 생성·수정한 파일 목록
4. 테스트 실행 결과
5. 수동 실행·확인 방법 (예: 로컬에서 cron을 임시로 바꾸거나 테스트용 실행 경로) 과 실제 실행은 하지 않았다는 사실
6. 장점, 단점, 제약 사항 (AGENTS.md 규칙). 예: `spring.batch.jdbc.initialize-schema: always`라 메타 테이블은 자동 생성됨
