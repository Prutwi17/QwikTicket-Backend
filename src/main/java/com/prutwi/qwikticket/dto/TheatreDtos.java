package com.prutwi.qwikticket.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.util.List;

public final class TheatreDtos {

    private TheatreDtos() {
    }

    // ---- catalogue -------------------------------------------------------

    public record TheatreDto(
            Long id,
            String name,
            String description,
            String city,
            String address,
            Double latitude,
            Double longitude,
            String phone,
            String status,
            String ownerName,
            Integer screenCount,
            // pricing + cancellation policy, so the UI can show the real terms up front
            BigDecimal convenienceFeePerTicket,
            BigDecimal convenienceFeePct,
            BigDecimal taxPct,
            Integer cancellationCutoffMinutes,
            BigDecimal cancellationFeePct
    ) {
    }

    public record ScreenDto(
            Long id,
            String name,
            List<String> rowLabels,
            List<String> rowTypes,
            Integer seatsPerRow,
            Integer aisleAfterSeat,
            Integer seatCount
    ) {
    }

    public record SeatDto(
            Long id,
            String rowLabel,
            Integer seatNumber,
            String seatType,
            BigDecimal priceMultiplier
    ) {
    }

    // ---- owner / admin writes --------------------------------------------

    public record CreateTheatreRequest(
            @NotBlank @Size(max = 150) String name,
            @Size(max = 500) String description,
            @NotBlank @Size(max = 80) String city,
            @NotBlank @Size(max = 255) String address,
            Double latitude,
            Double longitude,
            @Size(max = 20) String phone
    ) {
    }

    public record UpdateTheatreRequest(
            @Size(max = 150) String name,
            @Size(max = 500) String description,
            @Size(max = 80) String city,
            @Size(max = 255) String address,
            Double latitude,
            Double longitude,
            @Size(max = 20) String phone,
            String status
    ) {
    }

    public record PricingPolicyRequest(
            BigDecimal convenienceFeePerTicket,
            BigDecimal convenienceFeePct,
            BigDecimal taxPct,
            Integer cancellationCutoffMinutes,
            BigDecimal cancellationFeePct
    ) {
    }

    /**
     * A screen is declared as rows + a type per row; the individual seats are generated
     * from it, which is how an owner configures an auditorium in one request.
     */
    public record CreateScreenRequest(
            @NotBlank @Size(max = 80) String name,
            @NotEmpty(message = "A screen needs at least one row") List<String> rowLabels,
            @NotNull List<String> rowTypes,
            @NotNull(message = "seatsPerRow is required") Integer seatsPerRow,
            Integer aisleAfterSeat
    ) {
    }
}
