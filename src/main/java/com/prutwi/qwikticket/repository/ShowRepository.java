package com.prutwi.qwikticket.repository;

import com.prutwi.qwikticket.domain.Show;
import com.prutwi.qwikticket.domain.ShowStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

public interface ShowRepository extends JpaRepository<Show, Long> {

    @Query("""
            SELECT s FROM Show s
              JOIN FETCH s.movie
              JOIN FETCH s.screen sc
              JOIN FETCH sc.theatre
            WHERE s.id = :id
            """)
    Optional<Show> findWithDetails(@Param("id") Long id);

    @Query("""
            SELECT s FROM Show s
              JOIN FETCH s.movie
              JOIN FETCH s.screen sc
              JOIN FETCH sc.theatre
            WHERE sc.theatre.id = :theatreId
              AND s.startTime >= :from
              AND s.startTime < :to
              AND s.status = 'SCHEDULED'
            ORDER BY s.startTime
            """)
    List<Show> findBetween(@Param("theatreId") Long theatreId,
                           @Param("from") LocalDateTime from,
                           @Param("to") LocalDateTime to);

    @Query("""
            SELECT s FROM Show s
              JOIN FETCH s.movie
              JOIN FETCH s.screen sc
              JOIN FETCH sc.theatre
            WHERE s.id IN (
                SELECT sh.id FROM Show sh
                  JOIN sh.screen sc2
                  JOIN sc2.theatre t2
                WHERE t2.id = :theatreId
            )
              AND s.startTime >= :from AND s.startTime < :to
              AND s.status = :status
            ORDER BY s.startTime
            """)
    List<Show> findTheatreShowsBetween(@Param("theatreId") Long theatreId,
                                       @Param("from") LocalDateTime from,
                                       @Param("to") LocalDateTime to,
                                       @Param("status") ShowStatus status);

    @Query("""
            SELECT s FROM Show s
              JOIN FETCH s.movie m
              JOIN FETCH s.screen sc
              JOIN FETCH sc.theatre t
            WHERE m.id = :movieId
              AND t.status = 'APPROVED'
              AND s.startTime >= :from AND s.startTime < :to
              AND s.status = 'SCHEDULED'
            ORDER BY t.name, s.startTime
            """)
    List<Show> findMovieShowsBetween(@Param("movieId") Long movieId,
                                     @Param("from") LocalDateTime from,
                                     @Param("to") LocalDateTime to);

    @Query("""
            SELECT s FROM Show s
              JOIN FETCH s.movie
              JOIN FETCH s.screen sc
              JOIN FETCH sc.theatre t
            WHERE t.id = :theatreId
              AND s.startTime >= :from AND s.startTime < :to
            ORDER BY s.startTime
            """)
    List<Show> findForTheatreBetween(@Param("theatreId") Long theatreId,
                                     @Param("from") LocalDateTime from,
                                     @Param("to") LocalDateTime to);

    boolean existsByScreenIdAndStartTime(Long screenId, LocalDateTime startTime);

    @Query("SELECT s FROM Show s JOIN FETCH s.screen WHERE s.screen.id = :screenId AND s.startTime >= :from AND s.startTime < :to")
    List<Show> findOverlapping(@Param("screenId") Long screenId,
                               @Param("from") LocalDateTime from,
                               @Param("to") LocalDateTime to);
}
