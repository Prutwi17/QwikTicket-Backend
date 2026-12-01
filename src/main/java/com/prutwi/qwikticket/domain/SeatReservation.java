package com.prutwi.qwikticket.domain;

import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;

/**
 * Proof of ownership of one seat, present exactly while that seat is occupied.
 *
 * <p>The {@code UNIQUE(show_seat_id)} constraint here is the application's last line of
 * defence against double booking: two transactions that both believe they won will both
 * try to insert, and MySQL will accept exactly one of them. The loser rolls back with a
 * clean, translatable error instead of selling the same chair twice.
 *
 * <p>The row is deleted when the seat returns to the pool (booking cancelled or expired),
 * which is what allows a freed seat to be sold again without ever weakening the guarantee.
 */
@Entity
@Table(name = "seat_reservations",
        uniqueConstraints = @UniqueConstraint(name = "uq_seat_reservation", columnNames = "show_seat_id"))
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class SeatReservation {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @OneToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "show_seat_id", nullable = false, unique = true)
    private ShowSeat showSeat;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "booking_id", nullable = false)
    private Booking booking;

    @Column(name = "created_at", nullable = false, updatable = false)
    @Builder.Default
    private Instant createdAt = Instant.now();
}
