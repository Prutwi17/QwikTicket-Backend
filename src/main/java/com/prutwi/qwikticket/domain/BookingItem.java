package com.prutwi.qwikticket.domain;

import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;

/**
 * One seat inside one booking.
 *
 * <p>{@code show_seat_id} is {@code UNIQUE}. This is the last and strongest guard against
 * double booking: two concurrent transactions can both run their row locks, both think they
 * won, and both try to commit — but only one {@code INSERT} can succeed. The other fails
 * with a constraint violation and rolls back.
 */
@Entity
@Table(name = "booking_items",
        uniqueConstraints = @UniqueConstraint(name = "uq_booking_seat", columnNames = "show_seat_id"))
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class BookingItem {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "booking_id", nullable = false)
    private Booking booking;

    @OneToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "show_seat_id", nullable = false)
    private ShowSeat showSeat;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "seat_id", nullable = false)
    private Seat seat;

    /** Snapshot of the seat label at booking time, so history stays readable if seats change. */
    @Column(name = "seat_label", nullable = false, length = 16)
    private String seatLabel;

    @Enumerated(EnumType.STRING)
    @Column(name = "seat_type", nullable = false, length = 20)
    private SeatType seatType;

    @Column(name = "unit_price", nullable = false, precision = 10, scale = 2)
    private BigDecimal unitPrice;
}
