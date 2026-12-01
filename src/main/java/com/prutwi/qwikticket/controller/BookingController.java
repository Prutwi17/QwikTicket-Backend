package com.prutwi.qwikticket.controller;

import com.prutwi.qwikticket.domain.Role;
import com.prutwi.qwikticket.dto.BookingDtos.*;
import com.prutwi.qwikticket.security.CurrentUser;
import com.prutwi.qwikticket.security.UserPrincipal;
import com.prutwi.qwikticket.service.BookingService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/bookings")
public class BookingController {

    private final BookingService bookingService;

    public BookingController(BookingService bookingService) {
        this.bookingService = bookingService;
    }

    /**
     * Converts a seat hold into a booking awaiting payment.
     *
     * <p>The optional {@code Idempotency-Key} header makes retries safe: a client that
     * sends the same key twice gets the original booking back instead of a second one.
     */
    @PostMapping
    public ResponseEntity<BookingDetailDto> create(
            @Valid @RequestBody CreateBookingRequest request,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey) {
        UserPrincipal caller = CurrentUser.require();
        BookingDetailDto dto = bookingService.create(caller.id(), request, idempotencyKey);
        return ResponseEntity.status(HttpStatus.CREATED).body(dto);
    }

    @GetMapping
    public List<BookingDetailDto> mine() {
        return bookingService.listMine(CurrentUser.require().id());
    }

    @GetMapping("/{ref}")
    public BookingDetailDto get(@PathVariable String ref) {
        return bookingService.get(CurrentUser.require().id(), ref, isAdmin());
    }

    /** Captures payment and issues tickets. Safe to call repeatedly. */
    @PostMapping("/{ref}/pay")
    public BookingDetailDto pay(@PathVariable String ref, @Valid @RequestBody PaymentRequest request) {
        return bookingService.pay(CurrentUser.require().id(), ref, request);
    }

    /**
     * Creates the Razorpay order the Checkout widget is opened with. The amount
     * is decided here from the booking, never from the client.
     */
    @PostMapping("/{ref}/razorpay-order")
    public RazorpayOrderDto razorpayOrder(@PathVariable String ref) {
        return bookingService.createRazorpayOrder(CurrentUser.require().id(), ref);
    }

    /** "If I cancel now, exactly how much do I get back?" — no side effects. */
    @GetMapping("/{ref}/cancellation-quote")
    public CancellationQuoteDto cancellationQuote(@PathVariable String ref) {
        return bookingService.cancellationQuote(CurrentUser.require().id(), ref, isAdmin());
    }

    @PostMapping("/{ref}/cancel")
    public CancelResponse cancel(@PathVariable String ref,
                                 @RequestBody(required = false) CancelRequest request) {
        String reason = request == null ? null : request.reason();
        return bookingService.cancel(CurrentUser.require().id(), ref, reason, isAdmin());
    }

    private static boolean isAdmin() {
        return CurrentUser.require().role() == Role.ADMIN;
    }
}
