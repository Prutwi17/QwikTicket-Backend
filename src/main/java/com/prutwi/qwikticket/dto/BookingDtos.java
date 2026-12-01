package com.prutwi.qwikticket.dto;

import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;

public final class BookingDtos {

    private BookingDtos() {
    }

    public record CreateBookingRequest(
            @NotNull Long showId,
            @NotEmpty(message = "Pick at least one seat") List<Long> seatIds,
            /** Redeems the seat locks; ties the booking to the exact hold the user has. */
            @NotNull(message = "lockToken is required — hold your seats first") String lockToken
    ) {
    }

    /** {@code outcome} lets the mock gateway be exercised for both paths. */
    public record PaymentRequest(
            @NotEmpty String method,
            String outcome
    ) {
    }

    public record TicketDto(
            String ticketCode,
            String seatLabel,
            String seatType,
            BigDecimal price,
            String status,
            String qrDataUrl
    ) {
    }

    public record RefundDto(
            BigDecimal amount,
            BigDecimal feeDeducted,
            BigDecimal taxRefunded,
            String status,
            String reason,
            Instant createdAt,
            Instant processedAt
    ) {
    }

    public record BookingDetailDto(
            Long id,
            String bookingRef,
            String status,
            Long showId,
            LocalDateTime showStartTime,
            LocalDateTime showEndTime,
            String movieTitle,
            String moviePosterUrl,
            Long theatreId,
            String theatreName,
            String city,
            String address,
            String screenName,
            int seatsCount,
            List<SeatLine> seats,
            BigDecimal ticketSubtotal,
            BigDecimal convenienceFee,
            BigDecimal taxAmount,
            List<PricingDtos.TaxLine> taxBreakdown,
            BigDecimal totalAmount,
            BigDecimal refundAmount,
            Instant holdExpiresAt,
            long secondsUntilHoldExpires,
            Instant createdAt,
            Instant confirmedAt,
            Instant cancelledAt,
            List<TicketDto> tickets,
            RefundDto refund
    ) {
    }

    public record SeatLine(Long seatId, String label, String seatType, BigDecimal price) {
    }

    /** Whether the customer may cancel right now, and exactly what they would get back. */
    public record CancellationQuoteDto(
            boolean eligible,
            String reason,
            String bookingRef,
            String status,
            LocalDateTime showStartTime,
            long minutesUntilShow,
            int cutoffMinutes,
            BigDecimal paidAmount,
            BigDecimal cancellationCharge,
            BigDecimal taxRefunded,
            BigDecimal refundAmount,
            List<PricingDtos.TaxLine> taxBreakdown,
            String policyNote
    ) {
    }

    public record CancelRequest(
            @Size(max = 255) String reason
    ) {
    }

    public record CancelResponse(
            BookingDetailDto booking,
            RefundDto refund,
            String message
    ) {
    }
}
