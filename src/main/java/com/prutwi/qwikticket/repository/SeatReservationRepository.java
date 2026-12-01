package com.prutwi.qwikticket.repository;

import com.prutwi.qwikticket.domain.SeatReservation;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;

public interface SeatReservationRepository extends JpaRepository<SeatReservation, Long> {

    List<SeatReservation> findByBookingId(Long bookingId);

    List<SeatReservation> findByShowSeatIdIn(Collection<Long> showSeatIds);

    boolean existsByShowSeatId(Long showSeatId);

    /** Frees every seat a booking was holding — used on cancel and on expiry. */
    @Modifying
    @Query("DELETE FROM SeatReservation r WHERE r.booking.id = :bookingId")
    int deleteForBooking(@Param("bookingId") Long bookingId);
}
