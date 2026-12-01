package com.prutwi.qwikticket.repository;

import com.prutwi.qwikticket.domain.Movie;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.time.LocalDate;
import java.util.List;

public interface MovieRepository extends JpaRepository<Movie, Long> {

    List<Movie> findByActiveTrueOrderByReleaseDateDescTitleAsc();

    @Query("SELECT m FROM Movie m WHERE m.active = true AND (m.releaseDate IS NULL OR m.releaseDate <= :today)")
    List<Movie> findNowShowing(LocalDate today);

    @Query("SELECT m FROM Movie m WHERE m.active = true AND m.releaseDate > :today ORDER BY m.releaseDate")
    List<Movie> findComingSoon(LocalDate today);
}
