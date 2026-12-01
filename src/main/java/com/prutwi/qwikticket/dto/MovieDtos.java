package com.prutwi.qwikticket.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.LocalDate;

public final class MovieDtos {

    private MovieDtos() {
    }

    public record MovieDto(
            Long id,
            String title,
            String description,
            Integer durationMinutes,
            String genres,
            String languages,
            String certificate,
            BigDecimal rating,
            String posterUrl,
            String backdropUrl,
            LocalDate releaseDate,
            String phase // NOW_SHOWING | COMING_SOON
    ) {
    }

    public record MovieRequest(
            @NotBlank(message = "Title is required") @Size(max = 200) String title,
            @Size(max = 2000) String description,
            @NotNull(message = "durationMinutes is required") @Min(1) @Max(1000) Integer durationMinutes,
            @Size(max = 160) String genres,
            @Size(max = 200) String languages,
            @Size(max = 10) String certificate,
            @Min(0) @Max(10) BigDecimal rating,
            String posterUrl,
            String backdropUrl,
            LocalDate releaseDate,
            Boolean active
    ) {
    }
}
