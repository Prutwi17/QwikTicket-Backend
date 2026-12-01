package com.prutwi.qwikticket.dto;

import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

public final class ShowDtos {

    private ShowDtos() {
    }

    // ---- catalogue -------------------------------------------------------

    public record CreateShowRequest(
            @NotNull Long movieId,
            @NotNull Long screenId,
            @NotNull(message = "startTime is required") LocalDateTime startTime,
            @NotNull(message = "basePrice is required") BigDecimal basePrice
    ) {
    }

    public record ShowDto(
            Long id,
            Long movieId,
            String movieTitle,
            String moviePosterUrl,
            Integer movieDurationMinutes,
            Long screenId,
            String screenName,
            Long theatreId,
            String theatreName,
            String city,
            LocalDateTime startTime,
            LocalDateTime endTime,
            BigDecimal basePrice,
            String status,
            long totalSeats,
            long availableSeats,
            BigDecimal minPrice,
            BigDecimal maxPrice
    ) {
    }

    // ---- live seat map ---------------------------------------------------

    /**
     * One seat as seen by the buyer. {@code status} is the single value the UI keys off:
     * AVAILABLE / LOCKED / BOOKED / BLOCKED.
     */
    public record SeatMapSeat(
            Long showSeatId,
            Long seatId,
            String label,
            String rowLabel,
            Integer seatNumber,
            String seatType,
            BigDecimal price,
            String status,
            Integer secondsUntilFree
    ) {
    }

    public record SeatMapRow(String rowLabel, List<SeatMapSeat> seats) {
    }

    public record SeatMapResponse(
            Long showId,
            Long movieId,
            String movieTitle,
            String moviePosterUrl,
            LocalDateTime startTime,
            LocalDateTime endTime,
            Long screenId,
            String screenName,
            Long theatreId,
            String theatreName,
            String city,
            String address,
            Integer aisleAfterSeat,
            List<SeatMapRow> rows,
            long totalSeats,
            long availableSeats,
            long lockedSeats,
            long bookedSeats,
            BigDecimal minPrice,
            BigDecimal maxPrice,
            String serverTime
    ) {
    }

    // ---- locking ---------------------------------------------------------

    public record LockRequest(
            @NotNull(message = "showId is required") Long showId,
            @NotEmpty(message = "Pick at least one seat") List<Long> seatIds,
            /** Reusing a token renews it, which is how the countdown gets extended. */
            String lockToken
    ) {
    }

    public record LockResponse(
            String lockToken,
            String expiresAt,
            long secondsRemaining,
            List<SeatMapSeat> seats,
            /** Seats that could not be taken, with the reason. */
            List<RejectedSeat> rejected
    ) {
    }

    public record RejectedSeat(Long seatId, String label, String reason) {
    }
}
