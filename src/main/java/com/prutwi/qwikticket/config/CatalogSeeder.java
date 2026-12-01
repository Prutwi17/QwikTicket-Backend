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
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * The extended demo catalogue: 30 real movies (Marvel, Nolan, DC, anime,
 * Hollywood, Bollywood) and three more independent cinema owners with their
 * own theatres, screens and showtimes.
 *
 * <p>Unlike {@link DataSeeder} (which only fires on an empty database), this
 * seeder is <em>additive</em>: it checks titles / emails / theatre names and
 * inserts only what is missing, so it can be re-run on every boot against a
 * database that already has data. {@code @Order(2)} guarantees the base seed
 * has run first on a fresh install.
 */
@Component
@Order(2)
@ConditionalOnProperty(name = "qwikticket.seed.enabled", havingValue = "true", matchIfMissing = true)
public class CatalogSeeder implements CommandLineRunner {

    private static final Logger log = LoggerFactory.getLogger(CatalogSeeder.class);

    private static final int[][] SLOTS = {{10, 30}, {13, 45}, {17, 0}, {20, 30}};
    private static final BigDecimal[] SLOT_PRICES = {
            new BigDecimal("240.00"), new BigDecimal("240.00"),
            new BigDecimal("300.00"), new BigDecimal("360.00")};

    private final MovieRepository movieRepository;
    private final UserRepository userRepository;
    private final TheatreRepository theatreRepository;
    private final ScreenRepository screenRepository;
    private final SeatRepository seatRepository;
    private final ShowRepository showRepository;
    private final ShowSeatRepository showSeatRepository;
    private final PasswordEncoder passwordEncoder;

    public CatalogSeeder(MovieRepository movieRepository,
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
        int movies = addMovies();
        int owners = addOwnersAndTheatres();
        int shows = scheduleShows();
        log.info("Catalog seed complete: +{} movies, +{} cinema owners, +{} shows.",
                movies, owners, shows);
    }

    // ---- movies ----------------------------------------------------------

    private int addMovies() {
        Set<String> existing = new HashSet<>();
        for (Movie m : movieRepository.findAll()) {
            existing.add(m.getTitle().toLowerCase());
        }

        List<Movie> missing = new ArrayList<>();
        for (Spec spec : MOVIES) {
            if (!existing.contains(spec.title.toLowerCase())) {
                missing.add(movie(spec));
            }
        }
        movieRepository.saveAll(missing);
        return missing.size();
    }

    // ---- owners ----------------------------------------------------------

    private int addOwnersAndTheatres() {
        Set<String> ownerEmails = new HashSet<>();
        for (User u : userRepository.findAll()) {
            ownerEmails.add(u.getEmail().toLowerCase());
        }
        Set<String> theatreNames = new HashSet<>();
        for (Theatre t : theatreRepository.findAll()) {
            theatreNames.add(t.getName().toLowerCase());
        }

        int created = 0;
        for (OwnerSpec spec : OWNERS) {
            boolean needOwner = !ownerEmails.contains(spec.email.toLowerCase());
            if (needOwner) {
                userRepository.save(owner(spec));
                created++;
            }

            if (theatreNames.contains(spec.theatreName.toLowerCase())) {
                continue;
            }
            User owner = userRepository.findByEmailIgnoreCase(spec.email)
                    .orElseThrow(() -> new IllegalStateException("seed owner missing: " + spec.email));

            Theatre theatre = Theatre.builder()
                    .owner(owner)
                    .name(spec.theatreName)
                    .city(spec.city)
                    .address(spec.address)
                    .status(TheatreStatus.APPROVED)
                    .taxPct(spec.taxPct)
                    .cancellationCutoffMinutes(spec.cutoffMinutes)
                    .cancellationFeePct(spec.cancelFeePct)
                    .convenienceFeePerTicket(new BigDecimal("25.00"))
                    .build();
            theatreRepository.save(theatre);
            theatreNames.add(spec.theatreName.toLowerCase());

            for (ScreenSpec s : spec.screens) {
                Screen screen = Screen.builder()
                        .theatre(theatre)
                        .name(s.name)
                        .rowLabels(String.join(",", s.rows))
                        .rowTypes(String.join(",", s.types))
                        .seatsPerRow(s.seatsPerRow)
                        .aisleAfterSeat(s.aisleAfter)
                        .active(true)
                        .build();
                screenRepository.save(screen);
                seatRepository.saveAll(generateSeats(screen));
            }
        }
        return created;
    }

    // ---- showtimes -------------------------------------------------------

    /**
     * Fills the timetable on every approved screen: days 1–7 ahead at the four
     * standard slots, cycling through the whole movie pool so the new titles
     * are bookable at the established cinemas as well as the new ones.
     * Existing (screen, start) pairs are skipped, so re-runs add nothing.
     */
    private int scheduleShows() {
        List<Movie> pool = movieRepository.findByActiveTrueOrderByReleaseDateDescTitleAsc();
        if (pool.isEmpty()) {
            return 0;
        }

        List<Screen> screens = new ArrayList<>();
        for (Theatre theatre : theatreRepository.findAll()) {
            if (theatre.getStatus() == TheatreStatus.APPROVED) {
                screens.addAll(screenRepository.findByTheatreIdAndActiveTrue(theatre.getId()));
            }
        }

        LocalDate today = LocalDate.now();
        int created = 0;
        int cursor = 0;

        for (Screen screen : screens) {
            for (int day = 1; day <= 7; day++) {
                LocalDate date = today.plusDays(day);
                for (int s = 0; s < SLOTS.length; s++) {
                    LocalDateTime start = date.atTime(LocalTime.of(SLOTS[s][0], SLOTS[s][1]));
                    if (showRepository.existsByScreenIdAndStartTime(screen.getId(), start)) {
                        cursor++;
                        continue;
                    }
                    Movie movie = pool.get(cursor % pool.size());
                    cursor++;
                    createShow(screen, movie, start, SLOT_PRICES[s]);
                    created++;
                }
            }
        }
        return created;
    }

    // ---- data ------------------------------------------------------------

    private record Spec(String title, int minutes, String genres, String languages,
                        String cert, String rating, String releaseDate,
                        String description, String poster) {
    }

    private static final List<Spec> MOVIES = List.of(
            // ---- Marvel (10) ------------------------------------------------
            new Spec("Iron Man", 126, "Action, Sci-Fi", "English, Hindi", "UA13+",
                    "7.9", "2008-05-02",
                    "A billionaire industrialist builds a powered suit and becomes the hero he never meant to be.",
                    "/posters/iron-man.svg"),
            new Spec("The Avengers", 143, "Action, Sci-Fi", "English, Hindi", "UA13+",
                    "8.0", "2012-05-04",
                    "Earth's mightiest heroes assemble to stop a god who has stolen a weapon of unimaginable power.",
                    "/posters/the-avengers.svg"),
            new Spec("Captain America: The Winter Soldier", 136, "Action, Thriller", "English, Hindi", "UA13+",
                    "7.7", "2014-04-04",
                    "A shadow assassin from Steve Rogers' past surfaces, exposing a conspiracy inside S.H.I.E.L.D.",
                    "/posters/captain-america-the-winter-soldier.svg"),
            new Spec("Guardians of the Galaxy", 121, "Action, Adventure", "English, Hindi", "UA13+",
                    "7.9", "2014-08-01",
                    "A ragtag band of thieves and outlaws becomes the last thing standing between the galaxy and annihilation.",
                    "/posters/guardians-of-the-galaxy.svg"),
            new Spec("Black Panther", 134, "Action, Adventure", "English, Hindi", "UA13+",
                    "7.3", "2018-02-16",
                    "A newly crowned king must defend his hidden nation from enemies armed with stolen technology.",
                    "/posters/black-panther.svg"),
            new Spec("Avengers: Infinity War", 149, "Action, Adventure", "English, Hindi", "UA16+",
                    "8.4", "2018-04-27",
                    "The Avengers face a galactic tyrant collecting godlike stones before half of all life vanishes.",
                    "/posters/avengers-infinity-war.svg"),
            new Spec("Avengers: Endgame", 181, "Action, Adventure", "English, Hindi", "UA16+",
                    "8.4", "2019-04-26",
                    "After catastrophe, the surviving heroes attempt one impossible heist to undo everything.",
                    "/posters/avengers-endgame.svg"),
            new Spec("Spider-Man: Homecoming", 133, "Action, Adventure", "English, Hindi", "UA13+",
                    "7.4", "2017-07-07",
                    "A teenager in a high-tech suit tries to balance school life with stopping a weapons dealer.",
                    "/posters/spider-man-homecoming.svg"),
            new Spec("Doctor Strange", 115, "Action, Fantasy", "English, Hindi", "UA13+",
                    "7.5", "2016-11-04",
                    "A brilliant surgeon seeks healing in mysticism and becomes the last defence against darkness.",
                    "/posters/doctor-strange.svg"),
            new Spec("Thor: Ragnarok", 130, "Action, Comedy", "English, Hindi", "UA13+",
                    "7.9", "2017-11-03",
                    "Thor is imprisoned on a distant world and must fight his way home before his realm is destroyed.",
                    "/posters/thor-ragnarok.svg"),

            // ---- Christopher Nolan (5) -------------------------------------
            new Spec("Inception", 148, "Sci-Fi, Thriller", "English, Hindi", "UA16+",
                    "8.8", "2010-07-16",
                    "A skilled thief who steals secrets through dream-sharing is given the opposite task: plant an idea.",
                    "/posters/inception.svg"),
            new Spec("The Dark Knight", 152, "Action, Crime", "English, Hindi", "UA16+",
                    "9.0", "2008-07-18",
                    "A masked anarchist throws Gotham into chaos, testing how far a symbol of justice can fall.",
                    "/posters/the-dark-knight.svg"),
            new Spec("Interstellar", 169, "Adventure, Drama", "English, Hindi", "UA13+",
                    "8.7", "2014-11-07",
                    "With Earth dying, a team of explorers travels through a wormhole in search of humanity's next home.",
                    "/posters/interstellar.svg"),
            new Spec("Dunkirk", 106, "War, Thriller", "English", "UA16+",
                    "7.8", "2017-07-21",
                    "Soldiers trapped on a beach race time, sea and enemy fire to survive the evacuation.",
                    "/posters/dunkirk.svg"),
            new Spec("Oppenheimer", 180, "Biography, Drama", "English, Hindi", "A",
                    "8.3", "2023-07-21",
                    "The physicist who built the atomic bomb confronts the world he unmade.",
                    "/posters/oppenheimer.svg"),

            // ---- DC (5) -----------------------------------------------------
            new Spec("Man of Steel", 143, "Action, Sci-Fi", "English, Hindi", "UA13+",
                    "7.1", "2013-06-14",
                    "A young man with extraordinary powers embraces his destiny as Earth's last son.",
                    "/posters/man-of-steel.svg"),
            new Spec("Wonder Woman", 141, "Action, Fantasy", "English, Hindi", "UA13+",
                    "7.4", "2017-06-02",
                    "An Amazonian warrior leaves her hidden home to stop a war she believes man cannot win.",
                    "/posters/wonder-woman.svg"),
            new Spec("Aquaman", 143, "Action, Adventure", "English, Hindi", "UA13+",
                    "6.8", "2018-12-21",
                    "A half-human heir must claim the throne of Atlantis before his brother drags the surface world to war.",
                    "/posters/aquaman.svg"),
            new Spec("Shazam!", 132, "Action, Comedy", "English, Hindi", "UA13+",
                    "7.0", "2019-03-29",
                    "A troubled teen discovers he can become a superhero with one magic word — and inherits his mentor's enemies.",
                    "/posters/shazam.svg"),
            new Spec("The Batman", 176, "Crime, Drama", "English, Hindi", "UA16+",
                    "7.8", "2022-03-04",
                    "A vigilante detective pursues a killer who leaves cryptic messages for the city's corrupt elite.",
                    "/posters/the-batman.svg"),

            // ---- Anime (3) --------------------------------------------------
            new Spec("Spirited Away", 125, "Animation, Fantasy", "Japanese, English", "U",
                    "8.6", "2001-07-20",
                    "A sullen girl wanders into a spirit world and must work in a bathhouse to free her parents.",
                    "/posters/spirited-away.svg"),
            new Spec("Your Name", 106, "Animation, Romance", "Japanese, English", "UA13+",
                    "8.4", "2016-08-26",
                    "Two strangers discover a mysterious connection that transcends distance and time.",
                    "/posters/your-name.svg"),
            new Spec("Demon Slayer: Mugen Train", 117, "Animation, Action", "Japanese, English", "UA16+",
                    "8.2", "2020-10-16",
                    "A demon slayer and his companions board a train where a nightmare waits.",
                    "/posters/demon-slayer-mugen-train.svg"),

            // ---- Hollywood (5) ----------------------------------------------
            new Spec("Jurassic Park", 127, "Adventure, Sci-Fi", "English, Hindi", "UA13+",
                    "8.2", "1993-06-11",
                    "A theme park of resurrected dinosaurs collapses into terror when its systems fail.",
                    "/posters/jurassic-park.svg"),
            new Spec("Titanic", 195, "Drama, Romance", "English, Hindi", "UA13+",
                    "7.9", "1997-12-19",
                    "A doomed ocean liner becomes the setting for a love story that outlives the ship.",
                    "/posters/titanic.svg"),
            new Spec("The Matrix", 136, "Sci-Fi, Action", "English, Hindi", "A",
                    "8.7", "1999-03-31",
                    "A hacker discovers reality is a prison and joins the war to free humanity's mind.",
                    "/posters/the-matrix.svg"),
            new Spec("Avatar", 162, "Adventure, Sci-Fi", "English, Hindi", "UA13+",
                    "7.9", "2009-12-18",
                    "A paraplegic marine on an alien moon must choose between the mission that brought him and the people he came to destroy.",
                    "/posters/avatar.svg"),
            new Spec("Top Gun: Maverick", 130, "Action, Drama", "English, Hindi", "UA13+",
                    "8.2", "2022-05-27",
                    "A test pilot returns to train a detachment of graduates for a mission only the best can fly.",
                    "/posters/top-gun-maverick.svg"),

            // ---- Bollywood, new releases (2) --------------------------------
            new Spec("Jawan", 169, "Action, Thriller", "Hindi", "UA16+",
                    "7.0", "2023-09-07",
                    "A man with a buried grievance takes on the powerful, one impossible confrontation at a time.",
                    "/posters/jawan.svg"),
            new Spec("Stree 2", 149, "Comedy, Horror", "Hindi", "UA13+",
                    "6.8", "2024-08-15",
                    "A small town's legend returns, and this time the whole community must face what haunts it.",
                    "/posters/stree-2.svg"));

    private Movie movie(Spec s) {
        return Movie.builder()
                .title(s.title())
                .durationMinutes(s.minutes())
                .genres(s.genres())
                .languages(s.languages())
                .certificate(s.cert())
                .rating(new BigDecimal(s.rating()))
                .releaseDate(LocalDate.parse(s.releaseDate()))
                .description(s.description())
                .posterUrl(s.poster())
                .active(true)
                .build();
    }

    private record ScreenSpec(String name, List<String> rows, List<String> types,
                              int seatsPerRow, int aisleAfter) {
    }

    private record OwnerSpec(String name, String email, String password,
                             String theatreName, String city, String address,
                             BigDecimal taxPct, int cutoffMinutes, BigDecimal cancelFeePct,
                             List<ScreenSpec> screens) {
    }

    private static final List<OwnerSpec> OWNERS = List.of(
            new OwnerSpec("Simran Kaur", "owner3@qwikticket.dev", "owner1234",
                    "Aurora Screens", "Chandigarh", "Sector 17 Plaza, 22B",
                    new BigDecimal("18.00"), 90, new BigDecimal("10.00"),
                    List.of(
                            new ScreenSpec("Aurora Big",
                                    List.of("A", "B", "C", "D", "E", "F", "G", "H"),
                                    List.of("RECLINER", "PREMIUM", "PREMIUM", "STANDARD",
                                            "STANDARD", "STANDARD", "STANDARD", "STANDARD"),
                                    12, 6),
                            new ScreenSpec("Aurora Small",
                                    List.of("A", "B", "C", "D"),
                                    List.of("PREMIUM", "STANDARD", "STANDARD", "STANDARD"),
                                    10, 5))),

            new OwnerSpec("David Fernandes", "owner4@qwikticket.dev", "owner1234",
                    "Columbus Cinemas", "Kochi", "MG Road, Ernakulam",
                    new BigDecimal("12.00"), 120, new BigDecimal("12.00"),
                    List.of(
                            new ScreenSpec("Columbus 1",
                                    List.of("A", "B", "C", "D", "E"),
                                    List.of("RECLINER", "PREMIUM", "STANDARD", "STANDARD", "STANDARD"),
                                    14, 7))),

            new OwnerSpec("Aisha Khan", "owner5@qwikticket.dev", "owner1234",
                    "Heritage Talkies", "Hyderabad", "Banjara Hills Road 12",
                    new BigDecimal("18.00"), 60, new BigDecimal("8.00"),
                    List.of(
                            new ScreenSpec("Heritage One",
                                    List.of("A", "B", "C", "D", "E", "F"),
                                    List.of("RECLINER", "PREMIUM", "STANDARD", "STANDARD",
                                            "STANDARD", "STANDARD"),
                                    12, 6))));

    private User owner(OwnerSpec s) {
        return User.builder()
                .fullName(s.name())
                .email(s.email())
                .passwordHash(passwordEncoder.encode(s.password()))
                .role(Role.OWNER)
                .enabled(true)
                .build();
    }

    // ---- helpers (mirrors DataSeeder) ------------------------------------

    private List<Seat> generateSeats(Screen screen) {
        String[] rows = screen.rowLabelArray();
        String[] types = screen.rowTypeArray();
        List<Seat> seats = new ArrayList<>();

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
                    .price(basePrice.multiply(seat.getPriceMultiplier())
                            .setScale(2, java.math.RoundingMode.HALF_UP))
                    .build());
        }
    }
}
