package com.prutwi.qwikticket.repository;

import com.prutwi.qwikticket.domain.Screen;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface ScreenRepository extends JpaRepository<Screen, Long> {

    List<Screen> findByTheatreIdAndActiveTrue(Long theatreId);

    List<Screen> findByTheatreId(Long theatreId);

    Optional<Screen> findByTheatreIdAndNameIgnoreCase(Long theatreId, String name);

    @Query("SELECT s FROM Screen s JOIN FETCH s.theatre t JOIN FETCH t.owner WHERE s.id = :id")
    Optional<Screen> findWithTheatre(@Param("id") Long id);
}
