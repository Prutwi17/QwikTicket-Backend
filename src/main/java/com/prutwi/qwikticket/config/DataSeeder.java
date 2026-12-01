package com.prutwi.qwikticket.config;

import com.prutwi.qwikticket.domain.*;
import com.prutwi.qwikticket.repository.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.CommandLineRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.annotation.Order;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;

/**
 * Demo data so the app is explorable on first run: three accounts, a couple of
 * independent cinemas, and a few days of showtimes.
 *
 * <p>Seeding is skipped entirely once any movie exists, so it never fights real data, and
 * it can be switched off with {@code qwikticket.seed.enabled=false}.
 * {@link CatalogSeeder} (@Order 2)) runs after this and adds the extended catalogue.
 */
@Component
@Order(1)
@ConditionalOnProperty(name = "qwikticket.seed.enabled", havingValue = "true", matchIfMissing = true)
public class DataSeeder implements CommandLineRunner {

    private static final Logger log = LoggerFactory.getLogger(DataSeeder.class);

    private final MovieRepository movieRepository;
    private final UserRepository userRepository;
    private final TheatreRepository theatreRepository;
    private final ScreenRepository screenRepository;
    private final SeatRepository seatRepository;
    private final ShowRepository showRepository;
    private final ShowSeatRepository showSeatRepository;
    private final PasswordEncoder passwordEncoder;

    public DataSeeder(MovieRepository movieRepository,
                      UserRepository userRepository,
                      TheatreRepository theatreRepository,
                      ScreenRepository screenRepository,
                      SeatRepository seatRepository,
                      ShowRepository showRepository,
                      ShowSeatRepository showSeatRepository,
                      PasswordEncoder passwordEncoder) {
        this.movieRepository = movieRepository;
        this.userRepository = userRepository;
        this.theatreRepository = theatreRepository;
        this.screenRepository = screenRepository;
        this.seatRepository = seatRepository;
        this.showRepository = showRepository;
        this.showSeatRepository = showSeatRepository;
        this.passwordEncoder = passwordEncoder;
    }

    @Override
    @Transactional
    public void run(String... args) {
        if (movieRepository.count() > 0) {
            log.info("Seed skipped: database already has data.");
            return;
        }
        log.info("Seeding demo data...");

        User admin = user("Aarav Admin", "admin@qwikticket.dev", "admin1234", Role.ADMIN);
        User owner = user("Neha Nair", "owner@qwikticket.dev", "owner1234", Role.OWNER);
        User owner2 = user("Rahul Rao", "owner2@qwikticket.dev", "owner1234", Role.OWNER);
        User customer = user("Priya Sharma", "user@qwikticket.dev", "user1234", Role.CUSTOMER);
        userRepository.saveAll(List.of(admin, owner, owner2, customer));

        List<Movie> movies = List.of(
                movie("Midnight Circuit", 132, "Action, Sci-Fi", "English, Hindi", "UA16+",
                        new BigDecimal("8.4"), "2026-11-20",
                        "A courier with a stolen neural key races across a city that has already sold her out.",
                        "https://images.unsplash.com/photo-1489599849927-2ee91cede3ba?w=600"),
                movie("The Last Monsoon", 118, "Drama", "Hindi", "UA13+",
                        new BigDecimal("7.9"), "2026-11-14",
                        "Three generations wait out a storm that will not break, in a house full of things unsaid.",
                        "https://images.unsplash.com/photo-1440404653325-ab127d49abc1?w=600"),
                movie("Kite Season", 97, "Comedy, Family", "Hindi, Marathi", "U",
                        new BigDecimal("7.2"), "2026-11-28",
                        "A rooftop rivalry turns into the summer nobody in the colony will forget.",
                        "https://images.unsplash.com/photo-1517604931442-7e0c8ed2963c?w=600"),
                movie("Deep Field", 141, "Thriller", "English", "A",
                        new BigDecimal("8.1"), "2026-12-12",
                        "An astronomer finds a signal in the noise that was never meant to be heard.",
                        "https://images.unsplash.com/photo-1462331940025-496dfbfc7564?w=600"));
        movieRepository.saveAll(movies);

        Theatre orbit = theatre("Orbit Screens", "Bengaluru", "4th Block, Koramangala", owner,
                new BigDecimal("18.00"), 120, new BigDecimal("10.00"));
        Theatre chowk = theatre("Chowk Talkies", "Lucknow", "Hazratganj, 22 Cawley Road", owner2,
                new BigDecimal("15.00"), 90, new BigDecimal("8.00"));
        theatreRepository.saveAll(List.of(orbit, chowk));

        Screen orbitMain = screen(orbit, "Orbit Main", List.of("A", "B", "C", "D", "E", "F", "G", "H"),
                List.of("RECLINER", "PREMIUM", "PREMIUM", "STANDARD", "STANDARD", "STANDARD", "STANDARD", "STANDARD"),
                12, 6);
        Screen orbitMini = screen(orbit, "Orbit Mini", List.of("A", "B", "C", "D"),
                List.of("PREMIUM", "STANDARD", "STANDARD", "STANDARD"), 10, 5);
        Screen chowkHall = screen(chowk, "Chowk Hall", List.of("A", "B", "C", "D", "E"),
                List.of("RECLINER", "PREMIUM", "STANDARD", "STANDARD", "STANDARD"), 14, 7);
        screenRepository.saveAll(List.of(orbitMain, orbitMini, chowkHall));

        // Screens are only a row/type definition — the physical seats have to be
        // materialised from it, exactly as TheatreService.createScreen does at runtime.
        for (Screen screen : List.of(orbitMain, orbitMini, chowkHall)) {
            seatRepository.saveAll(generateSeats(screen));
        }

        LocalDate today = LocalDate.now();
        int[][] slots = {{10, 30}, {13, 45}, {17, 0}, {20, 30}};
        BigDecimal[] prices = {new BigDecimal("240.00"), new BigDecimal("240.00"),
                new BigDecimal("300.00"), new BigDecimal("360.00")};

        for (Screen screen : List.of(orbitMain, orbitMini, chowkHall)) {
            List<Movie> pool = screen == chowkHall ? List.of(movies.get(1), movies.get(2), movies.get(0))
                    : List.of(movies.get(0), movies.get(3), movies.get(1));
            for (int day = 0; day < 4; day++) {
                LocalDate date = today.plusDays(day);
                for (int s = 0; s < slots.length; s++) {
                    Movie movie = pool.get((day + s) % pool.size());
                    LocalDateTime start = date.atTime(LocalTime.of(slots[s][0], slots[s][1]));
                    if (start.isBefore(LocalDateTime.now().plusHours(1))) {
                        continue;
                    }
                    createShow(screen, movie, start, prices[s]);
                }
            }
        }

        log.info("Seed complete. Demo accounts: user@qwikticket.dev / user1234, "
                + "owner@qwikticket.dev / owner1234, admin@qwikticket.dev / admin1234");
    }

    // ---- helpers ---------------------------------------------------------

    private User user(String name, String email, String rawPassword, Role role) {
        return User.builder()
                .fullName(name)
                .email(email)
                .passwordHash(passwordEncoder.encode(rawPassword))
                .role(role)
                .enabled(true)
                .build();
    }

    private Movie movie(String title, int minutes, String genres, String languages, String cert,
                        BigDecimal rating, String releaseDate, String description, String poster) {
        return Movie.builder()
                .title(title)
                .durationMinutes(minutes)
                .genres(genres)
                .languages(languages)
                .certificate(cert)
                .rating(rating)
                .releaseDate(LocalDate.parse(releaseDate))
                .description(description)
                .posterUrl(poster)
                .active(true)
                .build();
    }

    private Theatre theatre(String name, String city, String address, User owner,
                            BigDecimal taxPct, int cutoffMinutes, BigDecimal cancelFeePct) {
        return Theatre.builder()
                .owner(owner)
                .name(name)
                .city(city)
                .address(address)
                .status(TheatreStatus.APPROVED)
                .taxPct(taxPct)
                .cancellationCutoffMinutes(cutoffMinutes)
                .cancellationFeePct(cancelFeePct)
                .convenienceFeePerTicket(new BigDecimal("25.00"))
                .build();
    }

    private Screen screen(Theatre theatre, String name, List<String> rows, List<String> types,
                          int seatsPerRow, int aisleAfter) {
        return Screen.builder()
                .theatre(theatre)
                .name(name)
                .rowLabels(String.join(",", rows))
                .rowTypes(String.join(",", types))
                .seatsPerRow(seatsPerRow)
                .aisleAfterSeat(aisleAfter)
                .active(true)
                .build();
    }

    /** Expands a screen's row definition into its physical seats. */
    private List<Seat> generateSeats(Screen screen) {
        String[] rows = screen.rowLabelArray();
        String[] types = screen.rowTypeArray();
        List<Seat> seats = new java.util.ArrayList<>();

        for (int r = 0; r < rows.length; r++) {
            SeatType type = SeatType.valueOf(types.length == 1 ? types[0] : types[r]);
            for (int n = 1; n <= screen.getSeatsPerRow(); n++) {
                seats.add(Seat.builder()
                        .screen(screen)
                        .rowLabel(rows[r])
                        .seatNumber(n)
                        .seatType(type)
                        .priceMultiplier(BigDecimal.valueOf(type.defaultMultiplier()))
                        .status("ACTIVE")
                        .build());
            }
        }
        return seats;
    }

    private void createShow(Screen screen, Movie movie, LocalDateTime start, BigDecimal basePrice) {
        Show show = Show.builder()
                .screen(screen)
                .movie(movie)
                .startTime(start)
                .endTime(start.plusMinutes(movie.getDurationMinutes() + 15))
                .basePrice(basePrice)
                .status(ShowStatus.SCHEDULED)
                .build();
        showRepository.save(show);

        for (Seat seat : seatRepository.findActiveByScreen(screen.getId())) {
            showSeatRepository.save(ShowSeat.builder()
                    .show(show)
                    .seat(seat)
                    .status(ShowSeatStatus.AVAILABLE)
                    .price(basePrice.multiply(seat.getPriceMultiplier()).setScale(2, java.math.RoundingMode.HALF_UP))
                    .build());
        }
    }
}
