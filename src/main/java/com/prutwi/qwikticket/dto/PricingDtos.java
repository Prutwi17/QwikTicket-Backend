package com.prutwi.qwikticket.dto;

import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;
import java.util.List;

/**
 * The transparent-pricing contract: every rupee the customer will be charged, itemised
 * before they commit to anything.
 */
public final class PricingDtos {

    private PricingDtos() {
    }

    public record QuoteRequest(
            @NotNull Long showId,
            @NotEmpty(message = "Pick at least one seat") List<Long> seatIds
    ) {
    }

    public record QuoteLine(Long seatId, String label, String seatType, BigDecimal price) {
    }

    public record TaxLine(String label, BigDecimal amount) {
    }

    public record QuoteResponse(
            Long showId,
            Long theatreId,
            String theatreName,
            String currency,
            int seatCount,
            List<QuoteLine> seats,
            BigDecimal ticketSubtotal,
            String convenienceFeeNote,
            BigDecimal convenienceFee,
            List<TaxLine> taxes,
            BigDecimal taxTotal,
            BigDecimal total,
            String cancellationNote,
            String holdNote
    ) {
    }
}
