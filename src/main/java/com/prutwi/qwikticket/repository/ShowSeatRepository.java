package com.prutwi.qwikticket.repository;

import com.prutwi.qwikticket.domain.ShowSeat;
import com.prutwi.qwikticket.domain.ShowSeatStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface ShowSeatRepository extends JpaRepository<ShowSeat, Long> {

    /**
     * The heart of the concurrency design.
     *
     * <p>Takes an exclusive row lock on exactly the requested seats, and — crucially —
     * always in {@code ORDER BY seat_id} order. Two transactions asking for overlapping
     * seats therefore queue in the same order instead of deadlocking on each other.
     *
     * <p>Must be called inside a transaction, otherwise the lock is released immediately.
     */
    @Query(value = """
            SELECT * FROM show_seats
             WHERE show_id = :showId
               AND seat_id IN (:seatIds)
             ORDER BY seat_id
               FOR UPDATE
            """, nativeQuery = true)
    List<ShowSeat> lockForUpdate(@Param("showId") Long showId,
                                 @Param("seatIds") Collection<Long> seatIds);

    @Query(value = """
            SELECT * FROM show_seats
             WHERE id IN (:ids)
             ORDER BY id
               FOR UPDATE
            """, nativeQuery = true)
    List<ShowSeat> lockByIds(@Param("ids") Collection<Long> ids);

    @Query("""
            SELECT ss FROM ShowSeat ss
              JOIN FETCH ss.seat s
            WHERE ss.show.id = :showId
            ORDER BY s.rowLabel, s.seatNumber
            """)
    List<ShowSeat> findGridWithSeats(@Param("showId") Long showId);

    @Query("""
            SELECT ss FROM ShowSeat ss
              JOIN FETCH ss.seat s
            WHERE ss.show.id = :showId AND ss.status = :status
            ORDER BY s.rowLabel, s.seatNumber
            """)
    List<ShowSeat> findGridWithSeatsByStatus(@Param("showId") Long showId,
                                             @Param("status") ShowSeatStatus status);

    Optional<ShowSeat> findByShowIdAndSeatId(Long showId, Long seatId);

    @Query("SELECT ss.show.id, ss.status, COUNT(ss) FROM ShowSeat ss WHERE ss.show.id IN (:showIds) GROUP BY ss.show.id, ss.status")
    List<Object[]> countByStatus(@Param("showIds") List<Long> showIds);

    @Query("SELECT ss.show.id, MIN(ss.price), MAX(ss.price) FROM ShowSeat ss WHERE ss.show.id IN (:showIds) GROUP BY ss.show.id")
    List<Object[]> priceRange(@Param("showIds") List<Long> showIds);

    List<ShowSeat> findByShowId(Long showId);

    @Query("SELECT ss FROM ShowSeat ss WHERE ss.show.id = :showId AND ss.seat.id IN (:seatIds)")
    List<ShowSeat> findByShowAndSeats(@Param("showId") Long showId,
                                      @Param("seatIds") Collection<Long> seatIds);

}
