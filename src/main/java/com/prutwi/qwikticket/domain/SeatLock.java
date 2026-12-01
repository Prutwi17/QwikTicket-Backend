package com.prutwi.qwikticket.domain;

import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;

/**
 * A temporary hold on one seat while the customer completes payment.
 *
 * <p>The {@code UNIQUE(show_seat_id)} constraint is the whole point: whichever transaction
 * inserts first wins, and the loser receives a constraint violation it can translate into a
 * clean "someone just took that seat" response. No application-level {@code if} statement
 * can decide that — only the database can.
 */
@Entity
@Table(name = "seat_locks",
        uniqueConstraints = @UniqueConstraint(name = "uq_seat_lock_target", columnNames = "show_seat_id"))
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class SeatLock {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @OneToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "show_seat_id", nullable = false, unique = true)
    private ShowSeat showSeat;

    /**
     * Denormalised copies of the show/seat ids. They exist so the cleanup sweep and the
     * event publisher can filter and report without navigating a join.
     */
    @Column(name = "show_id", nullable = false)
    private Long showId;

    @Column(name = "seat_id", nullable = false)
    private Long seatId;

    @Column(name = "lock_token", nullable = false, length = 36)
    private String lockToken;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id")
    private User user;

    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    @Builder.Default
    private Instant createdAt = Instant.now();

    public boolean isExpired(Instant now) {
        return !expiresAt.isAfter(now);
    }

    public long secondsRemaining(Instant now) {
        return Math.max(0, expiresAt.getEpochSecond() - now.getEpochSecond());
    }
}
