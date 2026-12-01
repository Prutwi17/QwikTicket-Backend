package com.prutwi.qwikticket.controller;

import com.prutwi.qwikticket.dto.PricingDtos.QuoteRequest;
import com.prutwi.qwikticket.dto.PricingDtos.QuoteResponse;
import com.prutwi.qwikticket.service.BookingService;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Pre-purchase price breakdown. Open to everyone so the customer sees the full cost —
 * tickets, convenience fee and GST split — before being asked to sign in or pay.
 */
@RestController
@RequestMapping("/api/pricing")
public class PricingController {

    private final BookingService bookingService;

    public PricingController(BookingService bookingService) {
        this.bookingService = bookingService;
    }

    @PostMapping("/quote")
    public QuoteResponse quote(@Valid @RequestBody QuoteRequest request) {
        return bookingService.quote(request.showId(), request.seatIds());
    }
}
