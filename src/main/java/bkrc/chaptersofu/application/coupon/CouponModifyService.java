package bkrc.chaptersofu.application.coupon;

import bkrc.chaptersofu.application.coupon.dto.CreateCouponRequest;
import bkrc.chaptersofu.application.coupon.exception.AlreadyUsedException;
import bkrc.chaptersofu.application.coupon.exception.ExpiredException;
import bkrc.chaptersofu.application.coupon.exception.IssuanceNotFoundException;
import bkrc.chaptersofu.application.coupon.exception.NotOwnerException;
import bkrc.chaptersofu.application.coupon.exception.NotStartedException;
import bkrc.chaptersofu.application.coupon.exception.SoldOutException;
import bkrc.chaptersofu.application.coupon.provided.CouponRegister;
import bkrc.chaptersofu.application.coupon.required.CouponRepository;
import bkrc.chaptersofu.application.coupon.required.IssuanceRepository;
import bkrc.chaptersofu.application.coupon.required.IssuanceRequestPublisher;
import bkrc.chaptersofu.application.coupon.required.IssuanceRequested;
import bkrc.chaptersofu.application.coupon.soldout.SoldOutState;
import bkrc.chaptersofu.application.support.AfterCommitExecutor;
import bkrc.chaptersofu.domain.coupon.Coupon;
import bkrc.chaptersofu.domain.coupon.Issuance;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.Objects;

// 클래스 단위 @Transactional 을 두지 않는다.
// 이유: download() 는 Redis·Kafka 만 사용하는데, 클래스 단위 트랜잭션이면 요청마다 DB 커넥션을 붙잡아
//       대량 발급 시 Hikari 풀(20개)이 고갈되고 요청이 줄을 서서 타임아웃이 났다.
// 주의: DB 를 쓰는 메서드(createCoupon, use 등)를 추가할 때는 메서드에 @Transactional 을 직접 붙여야 한다.
@Service
@RequiredArgsConstructor
@Slf4j
public class CouponModifyService implements CouponRegister {
    private final CouponService couponService;
    private final CouponRepository couponRepository;
    private final CouponRedisRepository couponRedisRepository;
    private final IssuanceRepository issuanceRepository;
    private final Clock couponClock;
    private final SoldOutState soldOutState;
    private final IssuanceRequestPublisher issuanceRequestPublisher;

    @Transactional
    @Override
    public Coupon createCoupon(CreateCouponRequest request) {
        Coupon coupon = couponRepository.save(
                new Coupon(
                        request.getName(),
                        request.getTotalQuantity(),
                        request.getValidityDays(),
                        request.getStartsAt()
                )
        );
        this.initStock(Objects.requireNonNull(coupon.getCouponId()), coupon.getTotalQuantity());
        return coupon;
    }

    @Override
    public Issuance download(Long couponId, Long memberId) {
        if (soldOutState.isSoldOut(couponId)) {
            // 품절 fast-path 차단 시 어떤 쿠폰인지 예외 메시지로 추적할 수 있도록 couponId 를 넘긴다.
            // 주의: couponId 가 null 이면 long 언박싱에서 NPE 가 나지만, isSoldOut(long) 호출에서 이미 먼저 발생한다.
            throw new SoldOutException(couponId);
        }
        Coupon coupon = couponService.getCoupon(couponId);
        LocalDateTime now = LocalDateTime.now();
        if (!coupon.isBookingOpen(now)) {
            throw new NotStartedException();
        }
        couponService.tryIssue(coupon.getCouponId(), memberId);
        LocalDateTime expiresAt = now.plusDays(coupon.getValidityDays());

        issuanceRequestPublisher.publish(
                new IssuanceRequested(
                        couponId,
                        memberId,
                        now,
                        expiresAt
                )
        );

        // 아직 DB 에 저장되기 전(비동기)이므로 id 가 없는 Issuance 를 응답용으로 반환한다.
        return new Issuance(
                memberId,
                couponId,
                now,
                expiresAt
        );
    }

    /**
     * 발급 내역(Issuance)을 사용 처리한다. 기존 IssuanceService.use 의 로직을 provided 인터페이스 구현으로 옮겼다.
     *
     * <p>주의: 상태 검사와 markUsed 사이에 같은 쿠폰에 대한 동시 요청이 들어오면 둘 다 통과할 수 있다.
     * 완전한 중복 사용 방지가 필요하면 Issuance 에 @Version(낙관적 락) 등을 추가해야 한다.
     *
     * <p>트랜잭션 필수: markUsed 는 엔티티 상태만 바꾸고 변경 감지(dirty checking)로 커밋 시 UPDATE 된다.
     * 트랜잭션이 없으면 변경이 DB 에 반영되지 않는데도 AfterCommitExecutor 가 완료 로그를 즉시 남겨,
     * 저장되지 않은 사용을 성공으로 기록하게 된다.
     */
    @Transactional
    @Override
    public Issuance use(Long issuanceId, Long memberId) {
        Issuance issuance = issuanceRepository.findById(issuanceId)
                .orElseThrow(() -> new IssuanceNotFoundException(issuanceId));

        // 타인 쿠폰이면 존재 여부를 숨기기 위해 "찾을 수 없음"과 같은 응답(EC4, 404)을 준다.
        if (issuance.getMemberId() != memberId) {
            throw new NotOwnerException(issuanceId, memberId);
        }

        switch (issuance.getStatus()) {
            case USED -> throw new AlreadyUsedException(issuanceId);
            case EXPIRED -> throw new ExpiredException(issuanceId);
            case ISSUED -> {
            }
        }

        // 상태가 아직 ISSUED 라도 만료 배치 반영 전일 수 있으므로 시각으로 한 번 더 확인한다.
        // 기존 MemberCoupon 사용 로직처럼 couponClock 기준 시각을 써서 서버 시간대에 영향받지 않게 한다.
        LocalDateTime now = LocalDateTime.now(couponClock);
        if (issuance.isExpired(now)) {
            throw new ExpiredException(issuanceId);
        }

        issuance.markUsed(now);
        // 쿠폰 사용 상태 변경이 실제 커밋된 이후 완료 로그를 남긴다.
        AfterCommitExecutor.execute(() -> log.info(
                "COUPON_USED issuanceId={} couponId={} memberId={}",
                issuanceId, issuance.getCouponId(), memberId
        ));
        return issuance;
    }

    public void initStock(long couponId, int totalQuantity) {
        couponRedisRepository.initStock(couponId, totalQuantity);
    }
}
