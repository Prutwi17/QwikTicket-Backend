package com.prutwi.qwikticket.support;

import com.prutwi.qwikticket.domain.*;
import com.prutwi.qwikticket.repository.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** Builds the minimum realistic fixture: one cinema, one screen, one seat, one show. */
@SpringBootTest
@ActiveProfiles("test")
public abstract class AbstractDbTest {

    @Autowired protected UserRepository userRepository;
    @Autowired protected TheatreRepository theatreRepository;
    @Autowired protected ScreenRepository screenRepository;
    @Autowired protected SeatRepository seatRepository;
    @Autowired protected MovieRepository movieRepository;
    @Autowired protected ShowRepository showRepository;
    @Autowired protected ShowSeatRepository showSeatRepository;
    @Autowired protected SeatLockRepository seatLockRepository;
    @Autowired protected SeatReservationRepository seatReservationRepository;
    @Autowired protected BookingRepository bookingRepository;

    public record Fixture(User user, Theatre theatre, Screen screen, Seat seat, Show show, ShowSeat showSeat) {
    }

    protected Fixture oneSeatShow() {
        return oneSeatShow(1);
    }

    /** @param seatCount how many seats the show has (all identical, STANDARD tier) */
    protected Fixture oneSeatShow(int seatCount) {
        User user = userRepository.save(User.builder()
                .fullName("Test User")
                .email("test-" + System.nanoTime() + "@example.com")
                .passwordHash("x")
                .role(Role.CUSTOMER)
                .enabled(true)
                .build());

        Theatre theatre = theatreRepository.save(Theatre.builder()
                .owner(user)
                .name("Test Screens")
                .city("Bengaluru")
                .address("1 Test Road")
                .status(TheatreStatus.APPROVED)
                .convenienceFeePerTicket(new BigDecimal("20.00"))
                .taxPct(new BigDecimal("18.00"))
                .cancellationCutoffMinutes(120)
                .cancellationFeePct(new BigDecimal("10.00"))
                .build());

        Screen screen = screenRepository.save(Screen.builder()
                .theatre(theatre)
                .name("Screen 1")
                .rowLabels("A")
                .rowTypes("STANDARD")
                .seatsPerRow(seatCount)
                .active(true)
                .build());

        Seat firstSeat = null;
        for (int n = 1; n <= seatCount; n++) {
            Seat seat = seatRepository.save(Seat.builder()
                    .screen(screen)
                    .rowLabel("A")
                    .seatNumber(n)
                    .seatType(SeatType.STANDARD)
                    .priceMultiplier(BigDecimal.ONE)
                    .status("ACTIVE")
                    .build());
            if (firstSeat == null) {
                firstSeat = seat;
            }
        }

        Movie movie = movieRepository.save(Movie.builder()
                .title("Concurrency: The Movie")
                .durationMinutes(120)
                .active(true)
                .build());

        LocalDateTime start = LocalDateTime.now().plusDays(1).withNano(0);
        Show show = showRepository.save(Show.builder()
                .screen(screen)
                .movie(movie)
                .startTime(start)
                .endTime(start.plusMinutes(135))
                .basePrice(new BigDecimal("250.00"))
                .status(ShowStatus.SCHEDULED)
                .build());

        ShowSeat firstShowSeat = null;
        for (Seat seat : seatRepository.findActiveByScreen(screen.getId())) {
            ShowSeat showSeat = showSeatRepository.save(ShowSeat.builder()
                    .show(show)
                    .seat(seat)
                    .status(ShowSeatStatus.AVAILABLE)
                    .price(new BigDecimal("250.00"))
                    .build());
            if (firstShowSeat == null) {
                firstShowSeat = showSeat;
            }
        }

        return new Fixture(user, theatre, screen, firstSeat, show, firstShowSeat);
    }
}
