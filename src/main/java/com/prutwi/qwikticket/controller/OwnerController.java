package com.prutwi.qwikticket.controller;

import com.prutwi.qwikticket.dto.BookingDtos.BookingDetailDto;
import com.prutwi.qwikticket.dto.ShowDtos.CreateShowRequest;
import com.prutwi.qwikticket.dto.ShowDtos.ShowDto;
import com.prutwi.qwikticket.dto.TheatreDtos.*;
import com.prutwi.qwikticket.security.CurrentUser;
import com.prutwi.qwikticket.service.BookingService;
import com.prutwi.qwikticket.service.ShowService;
import com.prutwi.qwikticket.service.TheatreService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * The operator surface for an independent cinema: register the hall, declare its screens,
 * set pricing and cancellation policy, schedule shows, and see what has been sold.
 */
@RestController
@RequestMapping("/api/owner")
public class OwnerController {

    private final TheatreService theatreService;
    private final ShowService showService;
    private final BookingService bookingService;

    public OwnerController(TheatreService theatreService, ShowService showService, BookingService bookingService) {
        this.theatreService = theatreService;
        this.showService = showService;
        this.bookingService = bookingService;
    }

    // ---- cinemas ---------------------------------------------------------

    @GetMapping("/theatres")
    public List<TheatreDto> myTheatres() {
        return theatreService.listForOwner(CurrentUser.require().id());
    }

    @PostMapping("/theatres")
    public ResponseEntity<TheatreDto> create(@Valid @RequestBody CreateTheatreRequest request) {
        TheatreDto dto = theatreService.create(CurrentUser.require().id(), request);
        return ResponseEntity.status(HttpStatus.CREATED).body(dto);
    }

    @PutMapping("/theatres/{id}")
    public TheatreDto update(@PathVariable Long id, @RequestBody UpdateTheatreRequest request) {
        return theatreService.update(CurrentUser.require().id(), id, request, isAdmin());
    }

    /** Sets the fee/tax/cancellation policy every quote is computed from. */
    @PutMapping("/theatres/{id}/policy")
    public TheatreDto policy(@PathVariable Long id, @RequestBody PricingPolicyRequest request) {
        return theatreService.updatePolicy(CurrentUser.require().id(), id, request, isAdmin());
    }

    // ---- screens ---------------------------------------------------------

    @GetMapping("/theatres/{id}/screens")
    public List<ScreenDto> screens(@PathVariable Long id) {
        theatreService.requireOwnedForOwner(id, CurrentUser.require().id());
        return theatreService.screens(id);
    }

    /** Declares a screen and generates its seats in one request. */
    @PostMapping("/theatres/{id}/screens")
    public ResponseEntity<ScreenDto> createScreen(@PathVariable Long id,
                                                  @Valid @RequestBody CreateScreenRequest request) {
        ScreenDto dto = theatreService.createScreen(CurrentUser.require().id(), id, request, isAdmin());
        return ResponseEntity.status(HttpStatus.CREATED).body(dto);
    }

    // ---- shows -----------------------------------------------------------

    @PostMapping("/shows")
    public ResponseEntity<ShowDto> createShow(@Valid @RequestBody CreateShowRequest request) {
        ShowDto dto = showService.create(CurrentUser.require().id(), request, isAdmin());
        return ResponseEntity.status(HttpStatus.CREATED).body(dto);
    }

    @PostMapping("/shows/{id}/cancel")
    public ShowDto cancelShow(@PathVariable Long id) {
        return showService.cancel(CurrentUser.require().id(), id, isAdmin());
    }

    @GetMapping("/shows")
    public List<ShowDto> shows(@RequestParam Long theatreId,
                               @RequestParam(required = false) String date) {
        theatreService.requireOwnedForOwner(theatreId, CurrentUser.require().id());
        return showService.forTheatre(theatreId, date);
    }

    // ---- sales -----------------------------------------------------------

    @GetMapping("/theatres/{id}/bookings")
    public List<BookingDetailDto> bookings(@PathVariable Long id) {
        theatreService.requireOwnedForOwner(id, CurrentUser.require().id());
        return bookingService.listForTheatre(id);
    }

    private static boolean isAdmin() {
        return CurrentUser.require().role() == com.prutwi.qwikticket.domain.Role.ADMIN;
    }
}
