package com.prutwi.qwikticket.repository;

import com.prutwi.qwikticket.domain.Ticket;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface TicketRepository extends JpaRepository<Ticket, Long> {

    @Query("""
            SELECT t FROM Ticket t
              JOIN FETCH t.bookingItem bi
              JOIN FETCH bi.seat
              JOIN FETCH t.booking
            WHERE t.booking.id = :bookingId
            """)
    List<Ticket> findByBookingWithItems(@Param("bookingId") Long bookingId);

    Optional<Ticket> findByTicketCode(String ticketCode);

    boolean existsByBookingItemId(Long bookingItemId);
}
