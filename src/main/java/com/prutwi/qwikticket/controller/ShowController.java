package com.prutwi.qwikticket.controller;

import com.prutwi.qwikticket.dto.ShowDtos.SeatMapResponse;
import com.prutwi.qwikticket.dto.ShowDtos.ShowDto;
import com.prutwi.qwikticket.service.ShowService;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/shows")
public class ShowController {

    private final ShowService showService;

    public ShowController(ShowService showService) {
        this.showService = showService;
    }

    @GetMapping("/{id}")
    public ShowDto get(@PathVariable Long id) {
        return showService.get(id);
    }

    /**
     * The live seat map: every seat's current status plus how many seconds remain before
     * a held seat is released. This is the endpoint clients poll (or complement with a
     * WebSocket subscription) to keep availability real-time.
     */
    @GetMapping("/{id}/seats")
    public SeatMapResponse seats(@PathVariable Long id) {
        return showService.seatMap(id);
    }
}
