package bkrc.chaptersofu.domain.coupon;

import jakarta.persistence.*;
import lombok.Getter;

import java.time.LocalDateTime;

@Entity
@Getter
@Table(name = "coupon")
public class Coupon {

    @Column(nullable = false, length = 80)
    private String name;

    @Column(name = "total_quantity", nullable = false)
    private int totalQuantity;

    @Column(name = "issued_quantity", nullable = false)
    private int issuedQuantity;

    @Column(name = "validity_days", nullable = false)
    private int validityDays;

    @Column(name = "starts_at")
    private LocalDateTime startsAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long couponId;

    protected Coupon() {
    }

    public Coupon(String name, int totalQuantity, int validityDays, LocalDateTime startsAt) {
        this(name, totalQuantity, 0, validityDays, startsAt, LocalDateTime.now(), null);
    }

    public Coupon(
            String name,
            int totalQuantity,
            int issuedQuantity,
            int validityDays,
            LocalDateTime startsAt,
            LocalDateTime createdAt,
            Long id
    ) {
        this.name = name;
        this.totalQuantity = totalQuantity;
        this.issuedQuantity = issuedQuantity;
        this.validityDays = validityDays;
        this.startsAt = startsAt;
        this.createdAt = createdAt;
        this.couponId = id;
    }

    public boolean isBookingOpen(LocalDateTime now) {
        return startsAt == null || !now.isBefore(startsAt);
    }

}
