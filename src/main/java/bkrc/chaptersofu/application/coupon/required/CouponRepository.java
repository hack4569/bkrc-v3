package bkrc.chaptersofu.application.coupon.required;

import bkrc.chaptersofu.domain.coupon.Coupon;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

public interface CouponRepository extends JpaRepository<Coupon, Long> {
    /**
     * 발급 트랜잭션 동안 쿠폰 행을 잠가 동시 요청이 설정 재고를 초과하지 못하게 합니다.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from Coupon c where c.couponId = :id")
    Optional<Coupon> findByIdForUpdate(@Param("id") Long id);

    @Modifying
    @Query("UPDATE Coupon c SET c.issuedQuantity = c.issuedQuantity + 1 WHERE c.id = :id")
    int incrementIssuedQuantity(@Param("id") Long id);
}
