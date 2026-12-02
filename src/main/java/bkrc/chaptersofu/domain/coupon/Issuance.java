package bkrc.chaptersofu.domain.coupon;

import jakarta.persistence.*;
import lombok.Getter;

import java.time.LocalDateTime;

@Entity
@Getter
@Table(
        name = "issuance",
        uniqueConstraints = {
                // 같은 회원의 같은 쿠폰 중복 발급을 DB 수준에서 차단한다. 실제 컬럼명(member_id)과 일치해야
                // Hibernate 스키마 생성/검증이 실패하지 않는다(기존 user_id 는 존재하지 않는 컬럼이었다).
                @UniqueConstraint(
                        name = "uk_issuance_member_coupon",
                        columnNames = {"member_id", "coupon_id"}
                )
        },
        indexes = {
                @Index(name = "idx_issuance_status", columnList = "status"),
                @Index(name = "idx_issuance_coupon", columnList = "coupon_id")
        }
)
public class Issuance {

    @Column(name = "member_id", nullable = false)
    private long memberId;

    @Column(name = "coupon_id", nullable = false)
    private long couponId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private IssuanceStatus status;

    @Column(name = "issued_at", nullable = false, updatable = false)
    private LocalDateTime issuedAt;

    @Column(name = "expires_at", nullable = false)
    private LocalDateTime expiresAt;

    @Column(name = "used_at")
    private LocalDateTime usedAt;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    protected Issuance() {
    }

    // 파라미터명을 엔티티 필드(memberId)와 맞춰 Kafka 메시지의 userId 와 혼동하지 않게 한다.
    public Issuance(long memberId, long couponId, LocalDateTime issuedAt, LocalDateTime expiresAt) {
        this(memberId, couponId, IssuanceStatus.ISSUED, issuedAt, expiresAt, null, null);
    }

    public Issuance(
            long memberId,
            long couponId,
            IssuanceStatus status,
            LocalDateTime issuedAt,
            LocalDateTime expiresAt,
            LocalDateTime usedAt,
            Long id
    ) {
        this.memberId = memberId;
        this.couponId = couponId;
        this.status = status;
        this.issuedAt = issuedAt;
        this.expiresAt = expiresAt;
        this.usedAt = usedAt;
        this.id = id;
    }

    public boolean isExpired(LocalDateTime now) {
        return !now.isBefore(expiresAt);
    }

    public void markUsed(LocalDateTime now) {
        this.status = IssuanceStatus.USED;
        this.usedAt = now;
    }
}
