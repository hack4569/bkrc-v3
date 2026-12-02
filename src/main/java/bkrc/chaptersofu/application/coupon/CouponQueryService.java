package bkrc.chaptersofu.application.coupon;

import bkrc.chaptersofu.application.coupon.provided.CouponFinder;
import bkrc.chaptersofu.application.coupon.required.CouponRepository;
import bkrc.chaptersofu.application.coupon.required.IssuanceRepository;
import bkrc.chaptersofu.domain.common.shared.ErrorCode;
import bkrc.chaptersofu.domain.coupon.Coupon;
import bkrc.chaptersofu.domain.coupon.CouponException;
import bkrc.chaptersofu.domain.coupon.Issuance;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
@Transactional(readOnly = true)
@RequiredArgsConstructor
public class CouponQueryService implements CouponFinder {
    private final CouponRepository couponRepository;
    private final IssuanceRepository issuanceRepository;

    // 기존 IssuanceService.findByUser 의 역할을 provided 인터페이스(CouponFinder) 구현으로 옮겼다.
    @Override
    public List<Issuance> getMine(Long memberId) {
        return issuanceRepository.findByMemberIdOrderByIssuedAtDesc(memberId);
    }

    @Override
    public Coupon getCoupon(Long couponId) {
        return couponRepository.findById(couponId)
                .orElseThrow(() -> new CouponException(ErrorCode.COUPON_NOT_FOUND, "couponId=" + couponId));
    }
}
