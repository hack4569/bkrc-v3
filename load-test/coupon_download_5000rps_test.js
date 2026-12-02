// 선착순 쿠폰 발급 API를 초당 5,000건으로 호출해 README의 목표 지표(p99, 정합성)를 검증하는 k6 스크립트입니다.
//
// 측정 대상: 발급 경로(Redis Lua 재고 차감 → Kafka 발행 → IssuanceWorker DB 저장)입니다.
//
// 실행 예시 (저장소 루트에서 실행해야 요약 파일이 load-test/ 아래에 저장됩니다):
//   k6 run -e COUPON_ID=1 -e TOKEN_SECRET=<서버 token.secret> load-test/coupon_download_5000rps_test.js
//
// 사전 준비:
//   1) 발급 시작 시각(starts_at)이 지난 새 쿠폰을 coupon 테이블에 생성
//   2) Redis 재고를 EXPECTED_SUCCESS_COUNT와 같게 설정 (재고 키를 채우는 코드가 없어 직접 넣어야 함)
//        redis-cli SET coupon:<COUPON_ID>:stock 100000
//        redis-cli DEL coupon:<COUPON_ID>:users coupon:<COUPON_ID>:sold_out
//   3) 종료 후 load-test/coupon_download_verify.sql로 issuance 테이블 정합성 확인
//
// 참고: JWT 필터는 회원 존재 여부를 조회하지 않고 issuance에도 member FK가 없어 테스트 회원 생성 SQL은 필요 없습니다.
// 주의: k6는 API 응답까지만 측정합니다. DB 저장은 Kafka 워커가 비동기로 하므로
//       "DB 확정까지 걸린 시간"은 verify SQL의 issued_at 분포와 consumer lag로 별도로 확인해야 합니다.
import http from 'k6/http';
import crypto from 'k6/crypto';
import encoding from 'k6/encoding';
import exec from 'k6/execution';
import { check, fail } from 'k6';
import { Counter, Rate, Trend } from 'k6/metrics';
import { SharedArray } from 'k6/data';

const BASE_URL = __ENV.BASE_URL || 'http://localhost:8080';
const COUPON_ID = Number(__ENV.COUPON_ID);
// 이번 테스트의 핵심 조건인 초당 5,000건을 기본값으로 둡니다.
const RATE_PER_SECOND = Number(__ENV.RATE_PER_SECOND || '5000');
const DURATION_SECONDS = Number(__ENV.DURATION_SECONDS || '30');
// 재고를 넉넉히 두어 대부분의 요청이 "품절 거절"이 아니라 실제 발급 경로(Redis 재고 차감 + Kafka 발행)를 타게 합니다.
const EXPECTED_SUCCESS_COUNT = Number(__ENV.EXPECTED_SUCCESS_COUNT || '100000');
const TOKEN_SECRET = __ENV.TOKEN_SECRET;
// README 목표값: 초당 5,000명이 30초 동안 요청할 때 API 응답 p99 5초(5,000ms) 미만
// 주의: 요청 타임아웃(10s)보다 작아야 타임아웃 실패와 지연 목표 미달이 구분됩니다.
const P99_TARGET_MS = Number(__ENV.P99_TARGET_MS || '5000');
const EXPECTED_REQUESTS = RATE_PER_SECOND * DURATION_SECONDS;
const EXPECTED_SOLD_OUT_COUNT = EXPECTED_REQUESTS - EXPECTED_SUCCESS_COUNT;
// 테스트 회원 ID 시작값으로, 준비 SQL의 생성 범위와 반드시 같아야 합니다.
const MEMBER_ID_BASE = '900000000000000000';

// 회원당 1장만 발급되므로 iteration마다 서로 다른 회원 ID를 사용합니다.
// SharedArray로 만들어 VU마다 15만 개 배열이 복제되지 않게 합니다.
const memberIds = new SharedArray('coupon 5000rps member IDs', () => {
    if (__ENV.MEMBER_IDS_FILE) {
        const rows = JSON.parse(open(__ENV.MEMBER_IDS_FILE));
        return rows.map((row) => String(row.member_id ?? row.memberId ?? row));
    }
    return Array.from({ length: EXPECTED_REQUESTS }, (_, index) =>
        addToDecimalString(MEMBER_ID_BASE, index + 1));
});

const downloadRequests = new Counter('coupon_download_requests');
const downloadSuccesses = new Counter('coupon_download_successes');
const downloadSoldOuts = new Counter('coupon_download_sold_outs');
const downloadUnexpectedFailures = new Counter('coupon_download_unexpected_failures');
const downloadUnexpectedErrorRate = new Rate('coupon_download_unexpected_error_rate');
const downloadResponseTime = new Trend('coupon_download_response_time_ms', true);

// 품절(409)은 정상적인 비즈니스 거절이므로 http_req_failed에서 실패로 집계하지 않습니다.
http.setResponseCallback(http.expectedStatuses(200, 409));

export const options = {
    scenarios: {
        coupon_download_5000_per_second: {
            // 서버 응답이 느려져도 매초 5,000건을 시작하는 open model입니다.
            // closed model(VU 고정)은 서버가 느려지면 요청 수도 줄어 실제 피크를 재현하지 못합니다.
            executor: 'constant-arrival-rate',
            rate: RATE_PER_SECOND,
            timeUnit: '1s',
            duration: `${DURATION_SECONDS}s`,
            // 필요한 VU 수 ≈ 초당 요청 수 × 평균 응답 시간(초)입니다.
            // 기본값(최대 6,000개)으로는 낼 수 있는 최대 요청 속도가 약 6,000 ÷ 평균 응답 시간(초)입니다.
            // 예: 평균 응답이 2초면 초당 약 3,000건이 한계이고, 나머지는 서버에 보내지 못하고 dropped_iterations로 버려집니다.
            // 응답이 느린 상황에서 초당 5,000건을 끝까지 보내려면 실행할 때 VU를 올리세요.
            //   -e PRE_ALLOCATED_VUS=10000 -e MAX_VUS=25000   (평균 2초면 10,000개, p99 목표 5초까지 버티려면 25,000개)
            // 테스트 도중 VU를 새로 만드는 작업은 느리므로, 상한(MAX_VUS)만 올리기보다 미리 만들 수(PRE_ALLOCATED_VUS)를 함께 올리는 편이 효과적입니다.
            // 주의: VU가 많을수록 k6 실행 머신의 메모리와 CPU를 많이 쓰므로, 같은 머신에서 서버를 함께 돌리면 측정값이 나빠질 수 있습니다.
            preAllocatedVUs: Number(__ENV.PRE_ALLOCATED_VUS || '1500'),
            maxVUs: Number(__ENV.MAX_VUS || '6000'),
            gracefulStop: '30s',
        },
    },
    thresholds: {
        // 정합성: 재고만큼만 발급되고 나머지는 모두 품절 응답이어야 합니다(초과 발급 0건).
        coupon_download_successes: [`count==${EXPECTED_SUCCESS_COUNT}`],
        coupon_download_sold_outs: [`count==${EXPECTED_SOLD_OUT_COUNT}`],
        // 5xx, 타임아웃 등 예상하지 못한 응답은 0건이어야 합니다.
        coupon_download_unexpected_failures: ['count==0'],
        coupon_download_unexpected_error_rate: ['rate==0'],
        // 응답 속도: README 목표 p99 5초(5,000ms) 미만
        coupon_download_response_time_ms: [`p(99)<${P99_TARGET_MS}`],
        // k6가 VU 부족으로 요청을 시작하지 못하면 "초당 5,000건"이 성립하지 않으므로 실패로 봅니다.
        dropped_iterations: ['count==0'],
        coupon_download_requests: [`count==${EXPECTED_REQUESTS}`],
    },
    summaryTrendStats: ['avg', 'min', 'med', 'max', 'p(90)', 'p(95)', 'p(99)'],
};

export function setup() {
    if (!Number.isInteger(COUPON_ID) || COUPON_ID <= 0) {
        fail('COUPON_ID 환경변수에 테스트할 쿠폰 ID를 입력하세요.');
    }
    if (!TOKEN_SECRET) {
        fail('TOKEN_SECRET 환경변수는 서버의 token.secret과 같아야 합니다.');
    }
    if (!Number.isInteger(RATE_PER_SECOND) || RATE_PER_SECOND <= 0
        || !Number.isInteger(DURATION_SECONDS) || DURATION_SECONDS <= 0) {
        fail('RATE_PER_SECOND와 DURATION_SECONDS는 1 이상의 정수여야 합니다.');
    }
    if (!Number.isInteger(EXPECTED_SUCCESS_COUNT) || EXPECTED_SUCCESS_COUNT <= 0
        || EXPECTED_SUCCESS_COUNT >= EXPECTED_REQUESTS) {
        fail('EXPECTED_SUCCESS_COUNT는 1 이상이며 전체 요청 수보다 작아야 합니다.');
    }
    if (memberIds.length < EXPECTED_REQUESTS) {
        fail(`서로 다른 회원 ID가 ${EXPECTED_REQUESTS}개 필요합니다. 현재=${memberIds.length}`);
    }

    // 쿠폰 목록 API(GET /v1/coupons)가 제거되어 사전 재고 확인을 API로 할 수 없습니다.
    // 시험 요청을 보내 확인하면 재고 1개가 실제로 차감되어 정합성 threshold가 틀어지므로 하지 않습니다.
    // 주의: Redis 재고(coupon:<id>:stock)가 EXPECTED_SUCCESS_COUNT와 다르면 성공/품절 건수 threshold가 실패합니다.
    return { startedAt: new Date().toISOString() };
}

export default function () {
    // iterationInTest는 전체 테스트에서 유일하므로 회원 ID가 중복 사용되지 않습니다.
    const index = exec.scenario.iterationInTest;
    const memberId = memberIds[index];
    if (memberId === undefined) {
        downloadUnexpectedFailures.add(1);
        downloadUnexpectedErrorRate.add(true);
        fail(`iteration ${index}에 대응하는 member_id가 없습니다.`);
    }

    const response = http.post(`${BASE_URL}/v1/coupons/${COUPON_ID}/download`, null, {
        headers: {
            Authorization: `Bearer ${createJwt(memberId)}`,
            'Content-Type': 'application/json',
        },
        tags: { endpoint: 'POST /v1/coupons/{couponId}/download' },
        // 서버가 막혀도 VU가 무한정 묶이지 않도록 제한합니다. 초과 시 예상치 못한 실패로 집계됩니다.
        timeout: '10s',
    });

    downloadRequests.add(1);
    downloadResponseTime.add(response.timings.duration);

    const body = parseBody(response);
    // 응답은 IssuanceResponse입니다. DB 저장은 Kafka 워커가 비동기로 하므로 응답 시점의 id는 null이 정상이고,
    // 따라서 id 존재 여부 대신 status=ISSUED로 "Redis 재고 차감 + Kafka 발행까지 성공"을 판정합니다.
    const issued = response.status === 200
        && Number(body?.couponId) === COUPON_ID
        && body?.status === 'ISSUED';
    // EC7: 재고 소진 에러 코드
    const soldOut = response.status === 409 && body?.errorCode === 'EC7';
    const expectedOutcome = check(response, {
        '발급 성공 또는 EC7 재고 소진 응답이다': () => issued || soldOut,
    });

    downloadUnexpectedErrorRate.add(!expectedOutcome);
    if (issued) {
        downloadSuccesses.add(1);
    } else if (soldOut) {
        downloadSoldOuts.add(1);
    } else {
        downloadUnexpectedFailures.add(1);
        // 초당 5,000건에서 실패가 몰리면 로그가 폭주하므로 앞쪽 일부만 출력합니다.
        if (index % 100 === 0) {
            console.error(`index=${index}, memberId=${memberId}, status=${response.status}, body=${response.body}`);
        }
    }
}

export function teardown(data) {
    console.log(`쿠폰 5000rps 부하테스트 완료: couponId=${COUPON_ID}, 시작=${data.startedAt}`);
    console.log(`예상 발급=${EXPECTED_SUCCESS_COUNT}, 예상 품절=${EXPECTED_SOLD_OUT_COUNT}`);
    // API 성공은 Kafka 발행까지만 의미하므로, DB 반영 여부는 워커 소비가 끝난 뒤 확인해야 합니다.
    console.log('Kafka consumer lag가 0이 된 뒤 load-test/coupon_download_verify.sql로 issuance 저장 건수와 중복 발급을 확인하세요.');
}

export function handleSummary(data) {
    const succeeded = metric(data, 'coupon_download_successes', 'count');
    const unexpectedFailures = metric(data, 'coupon_download_unexpected_failures', 'count');
    const p99 = rounded(metric(data, 'coupon_download_response_time_ms', 'p(99)'));
    const achievedRate = rounded(metric(data, 'coupon_download_requests', 'rate'));
    const dropped = metric(data, 'dropped_iterations', 'count');

    // README 목표 지표 표와 같은 기준으로 달성 여부를 한눈에 볼 수 있게 정리합니다.
    const summary = {
        test: {
            couponId: COUPON_ID,
            ratePerSecond: RATE_PER_SECOND,
            durationSeconds: DURATION_SECONDS,
            targetRequests: EXPECTED_REQUESTS,
            expectedSuccesses: EXPECTED_SUCCESS_COUNT,
            expectedSoldOuts: EXPECTED_SOLD_OUT_COUNT,
        },
        goals: {
            consistency: {
                target: '초과 발급 0건',
                overIssued: Math.max(0, succeeded - EXPECTED_SUCCESS_COUNT),
                passed: succeeded === EXPECTED_SUCCESS_COUNT,
            },
            throughput: {
                target: `${RATE_PER_SECOND} req/s, dropped 0건`,
                achievedRatePerSecond: achievedRate,
                dropped,
                passed: dropped === 0,
            },
            latency: {
                target: `p99 < ${P99_TARGET_MS}ms`,
                p99Ms: p99,
                passed: p99 < P99_TARGET_MS,
            },
            errors: {
                target: '예상치 못한 실패 0건',
                unexpectedFailures,
                passed: unexpectedFailures === 0,
            },
        },
        responseTimeMs: {
            average: rounded(metric(data, 'coupon_download_response_time_ms', 'avg')),
            median: rounded(metric(data, 'coupon_download_response_time_ms', 'med')),
            p90: rounded(metric(data, 'coupon_download_response_time_ms', 'p(90)')),
            p95: rounded(metric(data, 'coupon_download_response_time_ms', 'p(95)')),
            p99,
            max: rounded(metric(data, 'coupon_download_response_time_ms', 'max')),
        },
    };

    const json = JSON.stringify(summary, null, 2);
    return {
        stdout: `\n${json}\n`,
        'load-test/coupon-download-5000rps-summary.json': `${json}\n`,
    };
}

// 로그인 API를 거치지 않고 서버와 같은 시크릿으로 JWT를 직접 서명해 인증 비용을 테스트 대상에서 제외합니다.
function createJwt(memberId) {
    const now = Math.floor(Date.now() / 1000);
    const header = encoding.b64encode(JSON.stringify({ alg: 'HS256', typ: 'JWT' }), 'rawurl');
    const payload = encoding.b64encode(JSON.stringify({ sub: memberId, iat: now, exp: now + 3600 }), 'rawurl');
    const unsignedToken = `${header}.${payload}`;
    const signature = crypto.hmac('sha256', TOKEN_SECRET, unsignedToken, 'base64rawurl');
    return `${unsignedToken}.${signature}`;
}

function parseBody(response) {
    try {
        return response.json();
    } catch (_) {
        return null;
    }
}

function metric(data, metricName, field) {
    return data.metrics[metricName]?.values?.[field] ?? 0;
}

function rounded(number) {
    return Math.round(number * 100) / 100;
}

// Snowflake 크기의 ID를 Number로 바꾸면 정밀도가 손실되므로 문자열 상태로 더합니다.
function addToDecimalString(base, amount) {
    const digits = base.split('').map(Number);
    let carry = amount;
    for (let index = digits.length - 1; index >= 0 && carry > 0; index--) {
        const sum = digits[index] + (carry % 10);
        digits[index] = sum % 10;
        carry = Math.floor(carry / 10) + Math.floor(sum / 10);
    }
    if (carry > 0) digits.unshift(...String(carry).split('').map(Number));
    return digits.join('');
}
