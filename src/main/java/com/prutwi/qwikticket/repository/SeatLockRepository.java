package com.prutwi.qwikticket.repository;

import com.prutwi.qwikticket.domain.SeatLock;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface SeatLockRepository extends JpaRepository<SeatLock, Long> {

    Optional<SeatLock> findByLockToken(String lockToken);

    List<SeatLock> findByShowId(Long showId);

    @Query("SELECT l FROM SeatLock l JOIN FETCH l.showSeat ss JOIN FETCH ss.seat WHERE ss.show.id = :showId")
    List<SeatLock> findWithSeatsForShow(@Param("showId") Long showId);

    List<SeatLock> findByShowSeatIdIn(Collection<Long> showSeatIds);

    Optional<SeatLock> findByShowSeatId(Long showSeatId);

    long countByShowIdAndLockToken(Long showId, String lockToken);

    /** Locks whose deadline has passed, with the seat row already fetched for the sweep. */
    @Query("SELECT l FROM SeatLock l JOIN FETCH l.showSeat ss JOIN FETCH ss.seat WHERE l.expiresAt <= :now")
    List<SeatLock> findExpired(@Param("now") Instant now);

    @Query("""
            SELECT l FROM SeatLock l
              JOIN FETCH l.showSeat ss
              JOIN FETCH ss.seat
            WHERE l.showId = :showId AND l.expiresAt <= :now
            """)
    List<SeatLock> findExpiredForShow(@Param("showId") Long showId, @Param("now") Instant now);

    @Query("SELECT l FROM SeatLock l WHERE l.showId = :showId AND l.lockToken = :token")
    List<SeatLock> findForShowAndToken(@Param("showId") Long showId, @Param("token") String token);

    @Query("SELECT l FROM SeatLock l JOIN FETCH l.showSeat ss JOIN FETCH ss.seat WHERE l.lockToken = :token")
    List<SeatLock> findWithShowSeatByToken(@Param("token") String token);
}
