package bkrc.chaptersofu.adapter.messaging.kafka;

import bkrc.chaptersofu.application.coupon.required.IssuanceRequested;

import bkrc.chaptersofu.application.coupon.required.CouponRepository;
import bkrc.chaptersofu.application.coupon.required.IssuanceRepository;
import bkrc.chaptersofu.domain.coupon.Issuance;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
public class IssuanceTransactionalWriter {

    private final IssuanceRepository issuanceRepository;
    private final CouponRepository couponRepository;

    public IssuanceTransactionalWriter(
            IssuanceRepository issuanceRepository,
            CouponRepository couponRepository
    ) {
        this.issuanceRepository = issuanceRepository;
        this.couponRepository = couponRepository;
    }

    @Transactional
    public void insertAndIncrement(IssuanceRequested event) {
        // Kafka 메시지의 userId 는 발급 대상 회원 ID(memberId)와 같은 값이다.
        if (issuanceRepository.existsByMemberIdAndCouponId(event.getUserId(), event.getCouponId())) {
            return;
        }

        issuanceRepository.save(new Issuance(
                event.getUserId(),
                event.getCouponId(),
                event.getIssuedAt(),
                event.getExpiresAt()
        ));
        couponRepository.incrementIssuedQuantity(event.getCouponId());
    }

    @Transactional(readOnly = true)
    public boolean isAlreadyApplied(IssuanceRequested event) {
        return issuanceRepository.existsByMemberIdAndCouponId(event.getUserId(), event.getCouponId());
    }
}
