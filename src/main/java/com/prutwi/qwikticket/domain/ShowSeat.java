package com.prutwi.qwikticket.domain;

import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * The seat grid of one show — the row every lock and every booking actually contends on.
 *
 * <p>Materialising this per show (instead of computing availability by joining seats against
 * bookings) means contention is bounded by a single show's seat count, and
 * {@code SELECT ... FOR UPDATE} on it is a cheap, narrow row lock.
 *
 * <p>The optimistic {@code version} column is a second line of defence: an unexpected
 * concurrent write makes Hibernate throw {@code OptimisticLockException} rather than
 * silently overwriting.
 */
@Entity
@Table(name = "show_seats",
        uniqueConstraints = @UniqueConstraint(name = "uq_show_seat", columnNames = {"show_id", "seat_id"}))
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ShowSeat {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "show_id", nullable = false)
    private Show show;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "seat_id", nullable = false)
    private Seat seat;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    @Builder.Default
    private ShowSeatStatus status = ShowSeatStatus.AVAILABLE;

    /** Locked-in price for this seat in this show (base price x multiplier at creation time). */
    @Column(nullable = false, precision = 10, scale = 2)
    private BigDecimal price;

    @Version
    @Column(nullable = false)
    private Integer version;

    @Column(name = "updated_at", nullable = false)
    @Builder.Default
    private Instant updatedAt = Instant.now();
}
