package com.prutwi.qwikticket.repository;

import com.prutwi.qwikticket.domain.Seat;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface SeatRepository extends JpaRepository<Seat, Long> {

    @Query("SELECT s FROM Seat s WHERE s.screen.id = :screenId AND s.status = 'ACTIVE' ORDER BY s.rowLabel, s.seatNumber")
    List<Seat> findActiveByScreen(@Param("screenId") Long screenId);

    @Query("SELECT COUNT(s) FROM Seat s WHERE s.screen.id = :screenId AND s.status = 'ACTIVE'")
    long countActiveByScreen(@Param("screenId") Long screenId);

    boolean existsByScreenIdAndRowLabelAndSeatNumber(Long screenId, String rowLabel, Integer seatNumber);
}
