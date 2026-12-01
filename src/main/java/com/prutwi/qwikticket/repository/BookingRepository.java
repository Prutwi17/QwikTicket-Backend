package com.prutwi.qwikticket.repository;

import com.prutwi.qwikticket.domain.Booking;
import com.prutwi.qwikticket.domain.BookingStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface BookingRepository extends JpaRepository<Booking, Long> {

    @Query("""
            SELECT b FROM Booking b
              JOIN FETCH b.show s
              JOIN FETCH s.screen sc
              JOIN FETCH sc.theatre t
              JOIN FETCH b.user
            WHERE b.bookingRef = :ref
            """)
    Optional<Booking> findByRefWithDetails(@Param("ref") String ref);

    @Query("SELECT b FROM Booking b JOIN FETCH b.show s JOIN FETCH s.screen sc JOIN FETCH sc.theatre WHERE b.id = :id")
    Optional<Booking> findWithShowById(@Param("id") Long id);

    Optional<Booking> findByIdempotencyKey(String idempotencyKey);

    @Query("""
            SELECT b FROM Booking b
              JOIN FETCH b.show s
              JOIN FETCH s.screen sc
              JOIN FETCH sc.theatre t
            WHERE b.user.id = :userId
            ORDER BY b.createdAt DESC
            """)
    List<Booking> findAllForUser(@Param("userId") Long userId);

    @Query("""
            SELECT b FROM Booking b
              JOIN FETCH b.show s
              JOIN FETCH s.screen sc
              JOIN FETCH sc.theatre t
            WHERE b.status = :status AND b.holdExpiresAt <= :now
            """)
    List<Booking> findHoldsToExpire(@Param("status") BookingStatus status, @Param("now") Instant now);

    @Query("""
            SELECT b FROM Booking b
              JOIN FETCH b.show s
              JOIN FETCH s.screen sc
              JOIN FETCH sc.theatre t
            WHERE sc.theatre.id = :theatreId AND b.status = 'CONFIRMED'
            ORDER BY b.createdAt DESC
            """)
    List<Booking> findConfirmedForTheatre(@Param("theatreId") Long theatreId);
}
