/**
 * 품절 fast-path(Caffeine 로컬 캐시 + Redis 플래그)와 그 설정을 묶은 패키지.
 * <p>다운로드 시 Redis Lua 호출 전에 매진 여부를 먼저 걸러내는 역할만 하므로 유스케이스 서비스와 분리해 둔다.
 * 주의: 로컬 캐시 TTL(fast-path-ttl-ms) 동안은 실제 매진/재입고를 늦게 알 수 있다.
 */
package bkrc.chaptersofu.application.coupon.soldout;
