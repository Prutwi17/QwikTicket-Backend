package com.prutwi.qwikticket.controller;

import com.prutwi.qwikticket.dto.MovieDtos.MovieDto;
import com.prutwi.qwikticket.dto.MovieDtos.MovieRequest;
import com.prutwi.qwikticket.dto.TheatreDtos.TheatreDto;
import com.prutwi.qwikticket.service.MovieService;
import com.prutwi.qwikticket.service.TheatreService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/** Platform administration: approving cinemas and managing the film catalogue. */
@RestController
@RequestMapping("/api/admin")
public class AdminController {

    private final TheatreService theatreService;
    private final MovieService movieService;

    public AdminController(TheatreService theatreService, MovieService movieService) {
        this.theatreService = theatreService;
        this.movieService = movieService;
    }

    @GetMapping("/theatres/pending")
    public List<TheatreDto> pending() {
        return theatreService.listPending();
    }

    @PostMapping("/theatres/{id}/approve")
    public TheatreDto approve(@PathVariable Long id) {
        return theatreService.decide(id, true);
    }

    @PostMapping("/theatres/{id}/reject")
    public TheatreDto reject(@PathVariable Long id) {
        return theatreService.decide(id, false);
    }

    @GetMapping("/movies")
    public List<MovieDto> movies() {
        return movieService.list("ALL");
    }

    @PostMapping("/movies")
    public ResponseEntity<MovieDto> createMovie(@Valid @RequestBody MovieRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(movieService.create(request));
    }

    @PutMapping("/movies/{id}")
    public MovieDto updateMovie(@PathVariable Long id, @Valid @RequestBody MovieRequest request) {
        return movieService.update(id, request);
    }
}
