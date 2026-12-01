package com.prutwi.qwikticket.service;

import com.prutwi.qwikticket.common.*;
import com.prutwi.qwikticket.config.AppProperties;
import com.prutwi.qwikticket.domain.*;
import com.prutwi.qwikticket.dto.BookingDtos.*;
import com.prutwi.qwikticket.dto.PricingDtos.QuoteResponse;
import com.prutwi.qwikticket.dto.PricingDtos.TaxLine;
import com.prutwi.qwikticket.repository.*;
import com.prutwi.qwikticket.realtime.SeatEventPublisher;
import com.prutwi.qwikticket.security.CurrentUser;
import com.prutwi.qwikticket.security.UserPrincipal;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.*;

/**
 * The booking lifecycle: hold seats -> quote -> pay -> issue tickets -> (optionally) cancel.
 *
 * <p>Two independent mechanisms make concurrent booking safe, and both are enforced by the
 * database rather than by application logic:
 *
 * <ol>
 *   <li>{@code SELECT ... FOR UPDATE} on the {@code show_seats} rows, always in
 *       {@code ORDER BY seat_id} order so overlapping requests queue instead of
 *       deadlocking.</li>
 *   <li>A {@code UNIQUE} index on {@code seat_reservations.show_seat_id} — the transaction
 *       that inserts second fails and rolls back, which is what turns "100 users pressing
 *       Book at once" into "one succeeds, ninety-nine get a clean 409".</li>
 * </ol>
 *
 * <p>On top of that, {@code Idempotency-Key} makes a retried request return the original
 * booking instead of creating a second one — network retries are not double bookings.
 */
@Service
public class BookingService {

    private final BookingRepository bookingRepository;
    private final ShowRepository showRepository;
    private final ShowSeatRepository showSeatRepository;
    private final SeatLockRepository seatLockRepository;
    private final SeatReservationRepository seatReservationRepository;
    private final PaymentRepository paymentRepository;
    private final RefundRepository refundRepository;
    private final UserRepository userRepository;
    private final PricingService pricingService;
    private final SeatLockService seatLockService;
    private final TicketService ticketService;
    private final RazorpayService razorpayService;
    private final SeatEventPublisher publisher;
    private final AppProperties props;

    public BookingService(BookingRepository bookingRepository,
                          ShowRepository showRepository,
                          ShowSeatRepository showSeatRepository,
                          SeatLockRepository seatLockRepository,
                          SeatReservationRepository seatReservationRepository,
                          PaymentRepository paymentRepository,
                          RefundRepository refundRepository,
                          UserRepository userRepository,
                          PricingService pricingService,
                          SeatLockService seatLockService,
                          TicketService ticketService,
                          RazorpayService razorpayService,
                          SeatEventPublisher publisher,
                          AppProperties props) {
        this.bookingRepository = bookingRepository;
        this.showRepository = showRepository;
        this.showSeatRepository = showSeatRepository;
        this.seatLockRepository = seatLockRepository;
        this.seatReservationRepository = seatReservationRepository;
        this.paymentRepository = paymentRepository;
        this.refundRepository = refundRepository;
        this.userRepository = userRepository;
        this.pricingService = pricingService;
        this.seatLockService = seatLockService;
        this.ticketService = ticketService;
        this.razorpayService = razorpayService;
        this.publisher = publisher;
        this.props = props;
    }

    // ---- quoting ---------------------------------------------------------

    @Transactional(readOnly = true)
    public QuoteResponse quote(Long showId, List<Long> seatIds) {
        return pricingService.quote(showId, seatIds);
    }

    // ---- creating a hold -------------------------------------------------

    /**
     * Converts an existing seat hold into a PENDING_PAYMENT booking.
     *
     * <p>The hold is re-verified under a row lock here rather than trusted from the
     * earlier {@code /api/locks} call: between those two requests the seat could have
     * been paid for by someone else, or the timer could have run out.
     */
    @Transactional
    public BookingDetailDto create(Long userId, CreateBookingRequest request, String idempotencyKey) {
        if (idempotencyKey != null && !idempotencyKey.isBlank()) {
            Optional<Booking> existing = bookingRepository.findByIdempotencyKey(idempotencyKey.trim());
            if (existing.isPresent()) {
                Booking booking = existing.get();
                if (!booking.getUser().getId().equals(userId)) {
                    throw new ConflictException("That idempotency key is already in use.");
                }
                return toDetail(booking); // replay of the same request
            }
        }

        User user = userRepository.findById(userId)
                .orElseThrow(() -> new NotFoundException("Account not found."));
        Show show = showRepository.findWithDetails(request.showId())
                .orElseThrow(() -> new NotFoundException("That show does not exist."));
        seatLockService.validateShowIsOpen(show);

        List<Long> seatIds = request.seatIds().stream()
                .filter(Objects::nonNull).distinct().sorted().toList();
        if (seatIds.isEmpty()) {
            throw new BadRequestException("Pick at least one seat.");
        }
        if (seatIds.size() > props.booking().maxSeatsPerBooking()) {
            throw new BadRequestException("You can book at most "
                    + props.booking().maxSeatsPerBooking() + " seats at once.");
        }

        // ---- serialize against every other transaction touching these seats ----
        List<ShowSeat> rows = showSeatRepository.lockForUpdate(show.getId(), seatIds);
        if (rows.size() != seatIds.size()) {
            throw new BadRequestException("Some of those seats no longer exist. Please refresh the seat map.");
        }
        for (ShowSeat row : rows) {
            row.getSeat().label();
            row.getShow().getId();
        }

        Map<Long, SeatLock> locks = new HashMap<>();
        for (SeatLock lock : seatLockRepository.findByShowSeatIdIn(
                rows.stream().map(ShowSeat::getId).toList())) {
            locks.put(lock.getShowSeat().getId(), lock);
        }

        Instant now = Instant.now();
        for (ShowSeat row : rows) {
            if (row.getStatus() == ShowSeatStatus.BOOKED) {
                throw new ConflictException("Seat " + row.getSeat().label() + " was just booked by someone else.");
            }
            if (row.getStatus() == ShowSeatStatus.BLOCKED) {
                throw new BadRequestException("Seat " + row.getSeat().label() + " is not available.");
            }
            SeatLock lock = locks.get(row.getId());
            if (lock == null || lock.isExpired(now)) {
                throw new ConflictException("Your hold on seat " + row.getSeat().label()
                        + " expired. Please select your seats again.");
            }
            if (!lock.getLockToken().equals(request.lockToken())) {
                throw new ConflictException("Seat " + row.getSeat().label()
                        + " is being held by someone else right now.");
            }
        }

        // ---- price it with the exact same arithmetic the quote used ----
        Theatre theatre = show.getScreen().getTheatre();
        PricingService.Breakdown breakdown = pricingService.compute(
                theatre, rows.stream().map(ShowSeat::getPrice).toList());

        Instant holdExpiresAt = now.plus(props.booking().holdTtlSeconds(), ChronoUnit.SECONDS);

        Booking booking = Booking.builder()
                .bookingRef(newBookingRef())
                .user(user)
                .show(show)
                .theatre(theatre)
                .lockToken(request.lockToken())
                .status(BookingStatus.PENDING_PAYMENT)
                .seatsCount(rows.size())
                .ticketSubtotal(breakdown.subtotal())
                .convenienceFee(breakdown.convenienceFee())
                .taxAmount(breakdown.taxTotal())
                .taxBreakdown(serialiseTaxes(breakdown.taxes()))
                .totalAmount(breakdown.total())
                .idempotencyKey(idempotencyKey == null || idempotencyKey.isBlank() ? null : idempotencyKey.trim())
                .holdExpiresAt(holdExpiresAt)
                .build();

        for (ShowSeat row : rows) {
            BookingItem item = BookingItem.builder()
                    .booking(booking)
                    .showSeat(row)
                    .seat(row.getSeat())
                    .seatLabel(row.getSeat().label())
                    .seatType(row.getSeat().getSeatType())
                    .unitPrice(row.getPrice())
                    .build();
            booking.getItems().add(item);
        }
        bookingRepository.save(booking);

        // The hard guarantee goes in here: one row per seat, unique.
        List<SeatReservation> reservations = new ArrayList<>(rows.size());
        for (ShowSeat row : rows) {
            reservations.add(SeatReservation.builder()
                    .showSeat(row)
                    .booking(booking)
                    .build());
        }
        seatReservationRepository.saveAll(reservations);

        // Align the seat holds with the booking deadline so both lapse together.
        for (SeatLock lock : locks.values()) {
            if (lock.getLockToken().equals(request.lockToken())) {
                lock.setExpiresAt(holdExpiresAt);
            }
        }
        seatLockRepository.saveAll(locks.values());

        return toDetail(booking);
    }

    // ---- paying ----------------------------------------------------------

    /**
     * Opens a Razorpay order for a pending booking. The amount is taken from the
     * booking (never from the client), and the booking ref becomes the receipt
     * so {@code verifyPayment} can prove the order was ours.
     */
    @Transactional
    public RazorpayOrderDto createRazorpayOrder(Long userId, String bookingRef) {
        Booking booking = loadOwned(userId, bookingRef, false);
        if (booking.getStatus() == BookingStatus.CONFIRMED) {
            throw new BadRequestException("This booking is already paid.");
        }
        if (booking.getStatus() != BookingStatus.PENDING_PAYMENT) {
            throw new BadRequestException("This booking is " + statusWords(booking.getStatus()) + " and cannot be paid.");
        }
        if (booking.getHoldExpiresAt().isBefore(Instant.now())) {
            throw new ConflictException("Your seat hold expired before payment completed. Please select again.");
        }
        String orderId = razorpayService.createOrder(booking);
        long paise = booking.getTotalAmount().movePointRight(2).longValueExact();
        return new RazorpayOrderDto(orderId, paise, "INR", razorpayService.keyId());
    }

    /**
     * Captures payment and confirms the booking.
     *
     * <p>Deliberately idempotent: calling it again on an already-confirmed booking
     * returns the same result instead of charging or issuing tickets twice.
     */
    @Transactional
    public BookingDetailDto pay(Long userId, String bookingRef, PaymentRequest request) {
        Booking booking = loadOwned(userId, bookingRef, false);

        if (booking.getStatus() == BookingStatus.CONFIRMED) {
            return toDetail(booking);
        }
        if (booking.getStatus() != BookingStatus.PENDING_PAYMENT) {
            throw new BadRequestException("This booking is " + statusWords(booking.getStatus()) + " and cannot be paid.");
        }
        if (booking.getHoldExpiresAt().isBefore(Instant.now())) {
            throw new ConflictException("Your seat hold expired before payment completed. Please select again.");
        }

        boolean simulateFailure = request.outcome() != null
                && request.outcome().trim().equalsIgnoreCase("FAILURE");

        Payment payment = Payment.builder()
                .booking(booking)
                .method(request.method())
                .amount(booking.getTotalAmount())
                .status(PaymentStatus.CREATED)
                .build();

        if (simulateFailure) {
            payment.setStatus(PaymentStatus.FAILED);
            payment.setFailureReason("Simulated gateway decline");
            paymentRepository.save(payment);
            bookingRepository.save(booking);
            return toDetail(booking);
        }

        // ---- real gateway: verify before a single seat flips ----------------
        String providerRef = "MOCK-" + UUID.randomUUID();
        if (request.razorpay()) {
            // Throws (400/502/503) when the signature, the order, or the keys
            // don't check out — nothing is captured and the hold stays live.
            razorpayService.verifyPayment(booking,
                    request.razorpayOrderId(), request.razorpayPaymentId(), request.razorpaySignature());
            providerRef = request.razorpayPaymentId();
        }

        // ---- confirm: re-take the row locks and flip the grid ----
        List<SeatReservation> reservations = seatReservationRepository.findByBookingId(booking.getId());
        if (reservations.isEmpty()) {
            throw new ConflictException("Those seats are no longer held for you. Please start again.");
        }
        List<Long> showSeatIds = reservations.stream().map(r -> r.getShowSeat().getId()).toList();
        List<ShowSeat> rows = showSeatRepository.lockByIds(showSeatIds);
        if (rows.size() != showSeatIds.size()) {
            throw new ConflictException("Those seats are no longer available.");
        }

        Map<Long, SeatLock> locks = new HashMap<>();
        for (SeatLock lock : seatLockRepository.findByShowSeatIdIn(showSeatIds)) {
            locks.put(lock.getShowSeat().getId(), lock);
        }

        Instant now = Instant.now();
        for (ShowSeat row : rows) {
            if (row.getStatus() == ShowSeatStatus.BOOKED) {
                throw new ConflictException("Seat " + row.getSeat().label() + " was already booked.");
            }
            SeatLock lock = locks.get(row.getId());
            if (lock == null || lock.isExpired(now) || !lock.getLockToken().equals(booking.getLockToken())) {
                throw new ConflictException("Your hold on seat " + row.getSeat().label()
                        + " expired. Please select again.");
            }
            row.setStatus(ShowSeatStatus.BOOKED);
            row.setUpdatedAt(now);
        }
        showSeatRepository.saveAll(rows);

        // The hold has been redeemed; drop it (status is already BOOKED, so the seat
        // itself is untouched by the release).
        seatLockService.consumeByToken(booking.getLockToken());

        payment.setStatus(PaymentStatus.SUCCEEDED);
        payment.setProviderRef(providerRef);
        paymentRepository.save(payment);

        booking.setStatus(BookingStatus.CONFIRMED);
        booking.setConfirmedAt(now);
        bookingRepository.save(booking);

        ticketService.issueFor(booking);

        List<ShowSeat> changed = List.copyOf(rows);
        Long showId = booking.getShow().getId();
        AfterCommit.run(() -> publisher.seatsChanged(showId, changed, "BOOK"));

        return toDetail(booking);
    }

    // ---- reading ---------------------------------------------------------

    @Transactional(readOnly = true)
    public List<BookingDetailDto> listMine(Long userId) {
        return bookingRepository.findAllForUser(userId).stream().map(this::toDetail).toList();
    }

    /** Recent confirmed bookings for one cinema — the owner's simple revenue view. */
    @Transactional(readOnly = true)
    public List<BookingDetailDto> listForTheatre(Long theatreId) {
        return bookingRepository.findConfirmedForTheatre(theatreId).stream()
                .map(this::toDetail)
                .toList();
    }

    @Transactional(readOnly = true)
    public BookingDetailDto get(Long userId, String bookingRef, boolean admin) {
        return toDetail(loadOwned(userId, bookingRef, admin));
    }

    // ---- cancellation ----------------------------------------------------

    /** Exactly what the customer would get back if they cancelled right now. */
    @Transactional(readOnly = true)
    public CancellationQuoteDto cancellationQuote(Long userId, String bookingRef, boolean admin) {
        Booking booking = loadOwned(userId, bookingRef, admin);
        return buildCancellationQuote(booking);
    }

    /**
     * Cancels a confirmed booking, frees the seats, and raises the refund.
     *
     * <p>Eligibility is computed from the theatre's own policy (cutoff window + charge),
     * and the response states the arithmetic in full — the customer sees the charge, the
     * tax returned and the net refund as separate numbers.
     */
    @Transactional
    public CancelResponse cancel(Long userId, String bookingRef, String reason, boolean admin) {
        Booking booking = loadOwned(userId, bookingRef, admin);

        if (booking.getStatus() == BookingStatus.CANCELLED) {
            return new CancelResponse(toDetail(booking), refundDto(booking),
                    "This booking is already cancelled.");
        }
        if (booking.getStatus() != BookingStatus.CONFIRMED) {
            throw new BadRequestException("Only a confirmed booking can be cancelled.");
        }

        CancellationQuoteDto quote = buildCancellationQuote(booking);
        if (!quote.eligible()) {
            throw new ConflictException(quote.reason());
        }

        // ---- free the seats ----
        List<SeatReservation> reservations = seatReservationRepository.findByBookingId(booking.getId());
        List<Long> showSeatIds = reservations.stream().map(r -> r.getShowSeat().getId()).toList();
        List<ShowSeat> rows = showSeatRepository.lockByIds(showSeatIds);

        List<ShowSeat> changed = new ArrayList<>();
        for (ShowSeat row : rows) {
            row.getSeat().label();
            if (row.getStatus() == ShowSeatStatus.BOOKED) {
                row.setStatus(ShowSeatStatus.AVAILABLE);
                row.setUpdatedAt(Instant.now());
                changed.add(row);
            }
        }
        showSeatRepository.saveAll(changed);
        seatReservationRepository.deleteForBooking(booking.getId());
        ticketService.voidFor(booking.getId());

        // ---- money back ----
        Refund refund = Refund.builder()
                .booking(booking)
                .amount(quote.refundAmount())
                .feeDeducted(quote.cancellationCharge())
                .taxRefunded(quote.taxRefunded())
                .status(RefundStatus.PROCESSED)
                .reason(reason == null || reason.isBlank() ? "Customer cancelled" : reason.trim())
                .processedAt(Instant.now())
                .build();
        refundRepository.save(refund);

        booking.setStatus(BookingStatus.CANCELLED);
        booking.setCancelledAt(Instant.now());
        booking.setRefundAmount(quote.refundAmount());
        bookingRepository.save(booking);

        if (!changed.isEmpty()) {
            List<ShowSeat> snapshot = List.copyOf(changed);
            Long showId = booking.getShow().getId();
            AfterCommit.run(() -> publisher.seatsChanged(showId, snapshot, "CANCEL"));
        }

        return new CancelResponse(toDetail(booking), refundDto(booking),
                "Cancelled. ₹" + quote.refundAmount().toPlainString() + " will be refunded to your original payment method.");
    }

    // ---- scheduler -------------------------------------------------------

    /**
     * Reclaims seats whose payment window closed. Runs on a timer, and is the reason a
     * customer who abandons checkout does not permanently block everyone else.
     */
    @Transactional
    public int expireHolds() {
        List<Booking> stale = bookingRepository.findHoldsToExpire(
                BookingStatus.PENDING_PAYMENT, Instant.now());
        if (stale.isEmpty()) {
            return 0;
        }

        for (Booking booking : stale) {
            seatReservationRepository.deleteForBooking(booking.getId());
            booking.getItems().clear();
            booking.setStatus(BookingStatus.EXPIRED);
            bookingRepository.save(booking);
        }
        for (Booking booking : stale) {
            seatLockService.consumeByToken(booking.getLockToken());
        }
        seatLockService.sweepAll();
        return stale.size();
    }

    // ---- internals -------------------------------------------------------

    private CancellationQuoteDto buildCancellationQuote(Booking booking) {
        Show show = booking.getShow();
        Theatre theatre = booking.getTheatre();
        LocalDateTime now = LocalDateTime.now();
        long minutesUntilShow = ChronoUnit.MINUTES.between(now, show.getStartTime());
        int cutoff = theatre.getCancellationCutoffMinutes();

        PricingService.Breakdown original = new PricingService.Breakdown(
                booking.getTicketSubtotal(),
                booking.getConvenienceFee(),
                parseTaxes(booking.getTaxBreakdown()),
                booking.getTaxAmount(),
                booking.getTotalAmount());
        PricingService.RefundBreakdown refund = pricingService.refund(theatre, original);

        boolean notYetStarted = show.getStartTime().isAfter(now);
        boolean withinWindow = minutesUntilShow >= cutoff;
        boolean payable = booking.getStatus() == BookingStatus.CONFIRMED;

        String reason;
        if (!payable) {
            reason = "Only a confirmed booking can be cancelled (this one is "
                    + statusWords(booking.getStatus()).toLowerCase() + ").";
        } else if (!notYetStarted) {
            reason = "This show has already started.";
        } else if (!withinWindow) {
            reason = "The cancellation window closed " + cutoff
                    + " minutes before showtime, and this show starts in "
                    + minutesUntilShow + " minutes.";
        } else {
            reason = null;
        }

        return new CancellationQuoteDto(
                reason == null,
                reason,
                booking.getBookingRef(),
                booking.getStatus().name(),
                show.getStartTime(),
                Math.max(0, minutesUntilShow),
                cutoff,
                booking.getTotalAmount(),
                refund.cancellationCharge(),
                refund.taxRefunded(),
                refund.refundAmount(),
                parseTaxes(booking.getTaxBreakdown()),
                theatre.getCancellationFeePct().stripTrailingZeros().toPlainString()
                        + "% charge applies to tickets + convenience fee; tax is refunded in the same proportion.");
    }

    private Booking loadOwned(Long userId, String bookingRef, boolean admin) {
        Booking booking = bookingRepository.findByRefWithDetails(bookingRef)
                .orElseThrow(() -> new NotFoundException("Booking not found."));
        if (admin) {
            return booking;
        }
        if (!booking.getUser().getId().equals(userId)) {
            throw new ForbiddenException("That booking belongs to another account.");
        }
        return booking;
    }

    private BookingDetailDto toDetail(Booking booking) {
        List<SeatLine> lines = booking.getItems().stream()
                .map(i -> new SeatLine(i.getSeat().getId(), i.getSeatLabel(),
                        i.getSeatType().name(), i.getUnitPrice()))
                .toList();

        Show show = booking.getShow();
        Screen screen = show.getScreen();
        Theatre theatre = screen.getTheatre();

        long secondsLeft = booking.getStatus() == BookingStatus.PENDING_PAYMENT
                ? Math.max(0, booking.getHoldExpiresAt().getEpochSecond() - Instant.now().getEpochSecond())
                : 0;

        return new BookingDetailDto(
                booking.getId(),
                booking.getBookingRef(),
                booking.getStatus().name(),
                show.getId(),
                show.getStartTime(),
                show.getEndTime(),
                show.getMovie().getTitle(),
                show.getMovie().getPosterUrl(),
                theatre.getId(),
                theatre.getName(),
                theatre.getCity(),
                theatre.getAddress(),
                screen.getName(),
                booking.getSeatsCount(),
                lines,
                booking.getTicketSubtotal(),
                booking.getConvenienceFee(),
                booking.getTaxAmount(),
                parseTaxes(booking.getTaxBreakdown()),
                booking.getTotalAmount(),
                booking.getRefundAmount(),
                booking.getHoldExpiresAt(),
                secondsLeft,
                booking.getCreatedAt(),
                booking.getConfirmedAt(),
                booking.getCancelledAt(),
                booking.getStatus() == BookingStatus.CONFIRMED
                        ? ticketService.dtosFor(booking.getId())
                        : List.of(),
                refundDto(booking));
    }

    private RefundDto refundDto(Booking booking) {
        return refundRepository.findFirstByBookingIdOrderByCreatedAtDesc(booking.getId())
                .map(r -> new RefundDto(r.getAmount(), r.getFeeDeducted(), r.getTaxRefunded(),
                        r.getStatus().name(), r.getReason(), r.getCreatedAt(), r.getProcessedAt()))
                .orElse(null);
    }

    private static List<TaxLine> parseTaxes(String serialised) {
        if (serialised == null || serialised.isBlank()) {
            return List.of();
        }
        List<TaxLine> result = new ArrayList<>();
        for (String part : serialised.split("\\|")) {
            int idx = part.lastIndexOf(':');
            if (idx > 0) {
                try {
                    result.add(new TaxLine(part.substring(0, idx), new BigDecimal(part.substring(idx + 1))));
                } catch (NumberFormatException ignored) {
                    // skip a malformed segment rather than fail the whole response
                }
            }
        }
        return result;
    }

    private static String serialiseTaxes(List<TaxLine> taxes) {
        return taxes.stream()
                .map(t -> t.label() + ":" + t.amount().toPlainString())
                .reduce((a, b) -> a + "|" + b)
                .orElse("");
    }

    /** Short, collision-resistant, human-readable — and it reads well in a screenshot. */
    private static String newBookingRef() {
        return "QT" + Long.toString(System.currentTimeMillis(), 36).toUpperCase()
                + UUID.randomUUID().toString().substring(0, 6).toUpperCase();
    }

    private static String statusWords(BookingStatus status) {
        return switch (status) {
            case PENDING_PAYMENT -> "awaiting payment";
            case CONFIRMED -> "confirmed";
            case CANCELLED -> "cancelled";
            case EXPIRED -> "expired";
            case PAYMENT_FAILED -> "payment failed";
        };
    }

    /** Convenience for controllers that already know the caller. */
    public BookingDetailDto createForCurrentUser(CreateBookingRequest request, String idempotencyKey) {
        UserPrincipal principal = CurrentUser.require();
        return create(principal.id(), request, idempotencyKey);
    }
}
