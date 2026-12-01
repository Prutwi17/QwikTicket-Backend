package com.prutwi.qwikticket.service;

import com.prutwi.qwikticket.common.NotFoundException;
import com.prutwi.qwikticket.domain.Movie;
import com.prutwi.qwikticket.dto.MovieDtos.MovieDto;
import com.prutwi.qwikticket.dto.MovieDtos.MovieRequest;
import com.prutwi.qwikticket.repository.MovieRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;

@Service
public class MovieService {

    private final MovieRepository movieRepository;

    public MovieService(MovieRepository movieRepository) {
        this.movieRepository = movieRepository;
    }

    @Transactional(readOnly = true)
    public List<MovieDto> list(String phase) {
        LocalDate today = LocalDate.now();
        if ("COMING_SOON".equalsIgnoreCase(phase)) {
            return movieRepository.findComingSoon(today).stream().map(this::toDto).toList();
        }
        if ("ALL".equalsIgnoreCase(phase)) {
            return movieRepository.findByActiveTrueOrderByReleaseDateDescTitleAsc().stream()
                    .map(m -> toDto(m, null)).toList();
        }
        return movieRepository.findNowShowing(today).stream().map(m -> toDto(m, "NOW_SHOWING")).toList();
    }

    @Transactional(readOnly = true)
    public MovieDto get(Long id) {
        Movie movie = movieRepository.findById(id)
                .orElseThrow(() -> new NotFoundException("That movie no longer exists."));
        LocalDate today = LocalDate.now();
        String phase = movie.getReleaseDate() != null && movie.getReleaseDate().isAfter(today)
                ? "COMING_SOON" : "NOW_SHOWING";
        return toDto(movie, phase);
    }

    @Transactional(readOnly = true)
    public Movie requireActive(Long id) {
        Movie movie = movieRepository.findById(id)
                .orElseThrow(() -> new NotFoundException("That movie no longer exists."));
        if (!movie.isActive()) {
            throw new NotFoundException("That movie is no longer showing.");
        }
        return movie;
    }

    private MovieDto toDto(Movie m) {
        return toDto(m, null);
    }

    // ---- admin ------------------------------------------------------------

    @Transactional
    public MovieDto create(MovieRequest request) {
        Movie movie = Movie.builder()
                .title(request.title().trim())
                .description(trimToNull(request.description()))
                .durationMinutes(request.durationMinutes())
                .genres(trimToNull(request.genres()))
                .languages(trimToNull(request.languages()))
                .certificate(trimToNull(request.certificate()))
                .rating(request.rating())
                .posterUrl(trimToNull(request.posterUrl()))
                .backdropUrl(trimToNull(request.backdropUrl()))
                .releaseDate(request.releaseDate())
                .active(request.active() == null || request.active())
                .build();
        movieRepository.save(movie);
        return toDto(movie, null);
    }

    @Transactional
    public MovieDto update(Long id, MovieRequest request) {
        Movie movie = movieRepository.findById(id)
                .orElseThrow(() -> new NotFoundException("That movie no longer exists."));

        movie.setTitle(request.title().trim());
        if (request.description() != null) movie.setDescription(trimToNull(request.description()));
        movie.setDurationMinutes(request.durationMinutes());
        if (request.genres() != null) movie.setGenres(trimToNull(request.genres()));
        if (request.languages() != null) movie.setLanguages(trimToNull(request.languages()));
        if (request.certificate() != null) movie.setCertificate(trimToNull(request.certificate()));
        if (request.rating() != null) movie.setRating(request.rating());
        if (request.posterUrl() != null) movie.setPosterUrl(trimToNull(request.posterUrl()));
        if (request.backdropUrl() != null) movie.setBackdropUrl(trimToNull(request.backdropUrl()));
        if (request.releaseDate() != null) movie.setReleaseDate(request.releaseDate());
        if (request.active() != null) movie.setActive(request.active());

        movieRepository.save(movie);
        return toDto(movie, null);
    }

    private static String trimToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private MovieDto toDto(Movie m, String phase) {
        return new MovieDto(
                m.getId(), m.getTitle(), m.getDescription(), m.getDurationMinutes(),
                m.getGenres(), m.getLanguages(), m.getCertificate(), m.getRating(),
                m.getPosterUrl(), m.getBackdropUrl(), m.getReleaseDate(), phase);
    }
}
