package com.prutwi.qwikticket.repository;

import com.prutwi.qwikticket.domain.Theatre;
import com.prutwi.qwikticket.domain.TheatreStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface TheatreRepository extends JpaRepository<Theatre, Long> {

    List<Theatre> findByOwnerId(Long ownerId);

    List<Theatre> findByStatus(TheatreStatus status);

    @Query("SELECT t FROM Theatre t WHERE t.status = 'APPROVED' AND LOWER(t.city) = LOWER(:city)")
    List<Theatre> findApprovedByCity(@Param("city") String city);

    @Query("SELECT DISTINCT t.city FROM Theatre t WHERE t.status = 'APPROVED' ORDER BY t.city")
    List<String> findCitiesWithActiveTheatres();

    @Query("SELECT t FROM Theatre t WHERE t.status = 'APPROVED' ORDER BY t.name")
    List<Theatre> findAllApproved();
}
