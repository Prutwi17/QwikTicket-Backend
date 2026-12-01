package com.prutwi.qwikticket.controller;

import com.prutwi.qwikticket.dto.ShowDtos.ShowDto;
import com.prutwi.qwikticket.dto.TheatreDtos.ScreenDto;
import com.prutwi.qwikticket.dto.TheatreDtos.TheatreDto;
import com.prutwi.qwikticket.service.ShowService;
import com.prutwi.qwikticket.service.TheatreService;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/** Public cinema catalogue. */
@RestController
@RequestMapping("/api/theatres")
public class TheatreController {

    private final TheatreService theatreService;
    private final ShowService showService;

    public TheatreController(TheatreService theatreService, ShowService showService) {
        this.theatreService = theatreService;
        this.showService = showService;
    }

    @GetMapping
    public List<TheatreDto> list(@RequestParam(required = false) String city) {
        return theatreService.listApproved(city);
    }

    @GetMapping("/cities")
    public List<String> cities() {
        return theatreService.cities();
    }

    @GetMapping("/{id}")
    public TheatreDto get(@PathVariable Long id) {
        return theatreService.get(id);
    }

    @GetMapping("/{id}/screens")
    public List<ScreenDto> screens(@PathVariable Long id) {
        return theatreService.screens(id);
    }

    /** Schedule for one cinema on a date (defaults to today). */
    @GetMapping("/{id}/shows")
    public List<ShowDto> shows(@PathVariable Long id,
                               @RequestParam(required = false) String date) {
        return showService.forTheatre(id, date);
    }
}
