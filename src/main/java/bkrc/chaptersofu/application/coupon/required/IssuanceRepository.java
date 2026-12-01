package bkrc.chaptersofu.application.coupon.required;

import bkrc.chaptersofu.domain.coupon.Issuance;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

/**
 * 쿠폰 발급 내역(Issuance) 저장소.
 *
 * <p>Spring Data 파생 쿼리는 메서드명의 속성명을 엔티티 필드명으로 해석하므로,
 * 엔티티 필드(memberId)와 이름을 맞춰야 한다. 주의: userId 로 두면 애플리케이션 시작 시
 * "No property 'userId' found" 오류로 빈 생성이 실패한다.
 */
public interface IssuanceRepository extends JpaRepository<Issuance, Long> {

    // 내 쿠폰 목록: 최근 발급 순으로 보여준다.
    List<Issuance> findByMemberIdOrderByIssuedAtDesc(long memberId);

    // Kafka 재전송 등으로 같은 발급 요청이 다시 와도 한 번만 저장하기 위한 멱등성 검사.
    boolean existsByMemberIdAndCouponId(long memberId, long couponId);

    @Query("SELECT i.memberId FROM Issuance i WHERE i.couponId = :couponId")
    List<Long> findMemberIdsByCouponId(@Param("couponId") Long couponId);
}
