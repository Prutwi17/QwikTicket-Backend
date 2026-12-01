package com.prutwi.qwikticket.controller;

import com.prutwi.qwikticket.dto.MovieDtos.MovieDto;
import com.prutwi.qwikticket.dto.ShowDtos.ShowDto;
import com.prutwi.qwikticket.service.MovieService;
import com.prutwi.qwikticket.service.ShowService;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/movies")
public class MovieController {

    private final MovieService movieService;
    private final ShowService showService;

    public MovieController(MovieService movieService, ShowService showService) {
        this.movieService = movieService;
        this.showService = showService;
    }

    /** @param phase NOW_SHOWING (default), COMING_SOON or ALL */
    @GetMapping
    public List<MovieDto> list(@RequestParam(required = false) String phase) {
        return movieService.list(phase);
    }

    @GetMapping("/{id}")
    public MovieDto get(@PathVariable Long id) {
        return movieService.get(id);
    }

    /** Showtimes for a movie on a date (defaults to today), grouped per cinema. */
    @GetMapping("/{id}/shows")
    public List<ShowDto> shows(@PathVariable Long id,
                               @RequestParam(required = false) String date) {
        return showService.forMovie(id, date);
    }
}
