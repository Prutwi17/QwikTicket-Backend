package com.prutwi.qwikticket.service;

import com.prutwi.qwikticket.common.BadRequestException;
import com.prutwi.qwikticket.common.NotFoundException;
import com.prutwi.qwikticket.domain.Seat;
import com.prutwi.qwikticket.domain.Show;
import com.prutwi.qwikticket.domain.ShowSeat;
import com.prutwi.qwikticket.domain.Theatre;
import com.prutwi.qwikticket.dto.PricingDtos.*;
import com.prutwi.qwikticket.repository.ShowSeatRepository;
import com.prutwi.qwikticket.repository.TheatreRepository;
import com.prutwi.qwikticket.repository.ShowRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Transparent pricing.
 *
 * <p>One method computes the breakdown and both the pre-purchase quote and the persisted
 * booking call it, so the number a customer sees before paying can never drift from the
 * number they are charged after paying.
 *
 * <pre>
 *   ticket prices (per seat, tiered)     ->  ticket subtotal
 *   + convenience fee (flat + %)         ->  fee
 *   = taxable value
 *   + GST split into CGST / SGST         ->  tax
 *   = total payable
 * </pre>
 */
@Service
public class PricingService {

    private static final BigDecimal HUNDRED = new BigDecimal("100");

    private final ShowRepository showRepository;
    private final ShowSeatRepository showSeatRepository;
    private final TheatreRepository theatreRepository;

    public PricingService(ShowRepository showRepository,
                          ShowSeatRepository showSeatRepository,
                          TheatreRepository theatreRepository) {
        this.showRepository = showRepository;
        this.showSeatRepository = showSeatRepository;
        this.theatreRepository = theatreRepository;
    }

    /** The immutable arithmetic shared by quoting and booking. */
    public record Breakdown(BigDecimal subtotal, BigDecimal convenienceFee,
                            List<TaxLine> taxes, BigDecimal taxTotal, BigDecimal total) {
    }

    /**
     * Price a set of seats in a show. Seats already sold are refused here rather than at
     * checkout, so the customer finds out before entering payment details.
     */
    @Transactional(readOnly = true)
    public QuoteResponse quote(Long showId, List<Long> seatIds) {
        Show show = showRepository.findWithDetails(showId)
                .orElseThrow(() -> new NotFoundException("That show does not exist."));
        Theatre theatre = show.getScreen().getTheatre();

        List<ShowSeat> rows = resolve(showId, seatIds);
        for (ShowSeat row : rows) {
            if (row.getStatus() == com.prutwi.qwikticket.domain.ShowSeatStatus.BOOKED) {
                throw new BadRequestException("Seat " + row.getSeat().label() + " has already been booked.");
            }
        }

        Breakdown breakdown = compute(theatre, rows.stream().map(ShowSeat::getPrice).toList());
        List<QuoteLine> lines = rows.stream()
                .map(r -> new QuoteLine(r.getSeat().getId(), r.getSeat().label(),
                        r.getSeat().getSeatType().name(), r.getPrice()))
                .toList();

        return new QuoteResponse(
                show.getId(),
                theatre.getId(),
                theatre.getName(),
                "INR",
                lines.size(),
                lines,
                breakdown.subtotal(),
                feeNote(theatre, lines.size()),
                breakdown.convenienceFee(),
                breakdown.taxes(),
                breakdown.taxTotal(),
                breakdown.total(),
                cancellationNote(theatre),
                holdNote());
    }

    /**
     * The single source of the arithmetic. Deliberately pure: no I/O, no state — which is
     * exactly what makes it trivially testable.
     */
    public Breakdown compute(Theatre theatre, List<BigDecimal> seatPrices) {
        BigDecimal subtotal = seatPrices.stream()
                .reduce(BigDecimal.ZERO, BigDecimal::add)
                .setScale(2, RoundingMode.HALF_UP);

        // Convenience fee: flat per ticket, plus an optional percentage of the ticket value.
        BigDecimal flat = theatre.getConvenienceFeePerTicket()
                .multiply(BigDecimal.valueOf(seatPrices.size()))
                .setScale(2, RoundingMode.HALF_UP);
        BigDecimal pct = subtotal
                .multiply(theatre.getConvenienceFeePct())
                .divide(HUNDRED, 2, RoundingMode.HALF_UP);
        BigDecimal fee = flat.add(pct).setScale(2, RoundingMode.HALF_UP);

        BigDecimal taxable = subtotal.add(fee);
        BigDecimal taxTotal = taxable
                .multiply(theatre.getTaxPct())
                .divide(HUNDRED, 2, RoundingMode.HALF_UP);

        // GST is displayed as its two statutory halves rather than one opaque number.
        BigDecimal half = taxTotal.divide(new BigDecimal("2"), 2, RoundingMode.HALF_UP);
        BigDecimal cgstRate = theatre.getTaxPct().divide(new BigDecimal("2"), 2, RoundingMode.HALF_UP);
        List<TaxLine> taxes = new ArrayList<>(2);
        taxes.add(new TaxLine("CGST @" + cgstRate.stripTrailingZeros().toPlainString() + "%", half));
        taxes.add(new TaxLine("SGST @" + cgstRate.stripTrailingZeros().toPlainString() + "%",
                taxTotal.subtract(half)));

        BigDecimal total = taxable.add(taxTotal).setScale(2, RoundingMode.HALF_UP);
        return new Breakdown(subtotal, fee, taxes, taxTotal, total);
    }

    public List<ShowSeat> resolve(Long showId, List<Long> seatIds) {
        Set<Long> unique = new LinkedHashSet<>(seatIds);
        if (unique.isEmpty()) {
            throw new BadRequestException("Pick at least one seat.");
        }
        List<ShowSeat> rows = showSeatRepository.findByShowAndSeats(showId, unique);
        if (rows.size() != unique.size()) {
            throw new BadRequestException("Some of those seats no longer exist. Please refresh.");
        }
        return rows;
    }

    public String feeNote(Theatre theatre, int tickets) {
        StringBuilder sb = new StringBuilder();
        if (theatre.getConvenienceFeePerTicket().signum() > 0) {
            sb.append("₹").append(theatre.getConvenienceFeePerTicket().stripTrailingZeros().toPlainString())
                    .append(" x ").append(tickets).append(" ticket").append(tickets > 1 ? "s" : "");
        }
        if (theatre.getConvenienceFeePct().signum() > 0) {
            if (sb.length() > 0) {
                sb.append(" + ");
            }
            sb.append(theatre.getConvenienceFeePct().stripTrailingZeros().toPlainString())
                    .append("% of ticket value");
        }
        return sb.length() == 0 ? "No convenience fee" : sb.toString();
    }

    public String cancellationNote(Theatre theatre) {
        return "Free cancellation up to " + theatre.getCancellationCutoffMinutes()
                + " minutes before showtime; after that a "
                + theatre.getCancellationFeePct().stripTrailingZeros().toPlainString()
                + "% charge applies to tickets and fees.";
    }

    public String holdNote() {
        return "Seats are held for you while you pay and released automatically if payment is not completed in time.";
    }

    /**
     * Refund arithmetic for a cancellation — the mirror image of {@link #compute}, so the
     * customer can be told exactly what is kept and why.
     */
    public record RefundBreakdown(BigDecimal cancellationCharge, BigDecimal taxRefunded,
                                  BigDecimal refundAmount) {
    }

    public RefundBreakdown refund(Theatre theatre, Breakdown original) {
        BigDecimal rate = theatre.getCancellationFeePct().divide(HUNDRED, 4, RoundingMode.HALF_UP);

        BigDecimal chargeable = original.subtotal().add(original.convenienceFee());
        BigDecimal charge = chargeable.multiply(rate).setScale(2, RoundingMode.HALF_UP);

        // Tax is returned in the same proportion in which the charge is kept.
        BigDecimal taxRetained = original.taxTotal().multiply(rate).setScale(2, RoundingMode.HALF_UP);
        BigDecimal taxRefunded = original.taxTotal().subtract(taxRetained);

        BigDecimal refund = original.total().subtract(charge).subtract(taxRetained)
                .setScale(2, RoundingMode.HALF_UP);
        if (refund.signum() < 0) {
            refund = BigDecimal.ZERO;
        }
        return new RefundBreakdown(charge, taxRefunded, refund);
    }

    public static BigDecimal priceOf(Seat seat, BigDecimal basePrice) {
        return basePrice.multiply(seat.getPriceMultiplier()).setScale(2, RoundingMode.HALF_UP);
    }
}
