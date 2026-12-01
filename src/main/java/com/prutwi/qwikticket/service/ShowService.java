package com.prutwi.qwikticket.service;

import com.prutwi.qwikticket.common.BadRequestException;
import com.prutwi.qwikticket.common.NotFoundException;
import com.prutwi.qwikticket.domain.*;
import com.prutwi.qwikticket.dto.ShowDtos.*;
import com.prutwi.qwikticket.repository.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.*;

/**
 * Show scheduling and the live seat map that buyers actually look at.
 *
 * <p>Creating a show materialises its whole seat grid once ({@code show_seats}), pricing
 * every seat from {@code basePrice x seatMultiplier}. From then on availability, locking and
 * booking are all single-row operations on that grid — no joins against bookings at read
 * time, which is what keeps the seat map fast under load.
 */
@Service
public class ShowService {

    /** Minutes of turnaround slotted in after a film so two shows cannot overlap. */
    private static final int TURNAROUND_MINUTES = 15;

    private final ShowRepository showRepository;
    private final ShowSeatRepository showSeatRepository;
    private final ScreenRepository screenRepository;
    private final SeatRepository seatRepository;
    private final MovieService movieService;
    private final TheatreService theatreService;
    private final SeatLockService seatLockService;

    public ShowService(ShowRepository showRepository,
                       ShowSeatRepository showSeatRepository,
                       ScreenRepository screenRepository,
                       SeatRepository seatRepository,
                       MovieService movieService,
                       TheatreService theatreService,
                       SeatLockService seatLockService) {
        this.showRepository = showRepository;
        this.showSeatRepository = showSeatRepository;
        this.screenRepository = screenRepository;
        this.seatRepository = seatRepository;
        this.movieService = movieService;
        this.theatreService = theatreService;
        this.seatLockService = seatLockService;
    }

    // ---- owner -----------------------------------------------------------

    @Transactional
    public ShowDto create(Long ownerId, CreateShowRequest request, boolean isAdmin) {
        Movie movie = movieService.requireActive(request.movieId());

        Screen screen = screenRepository.findWithTheatre(request.screenId())
                .orElseThrow(() -> new NotFoundException("Screen not found."));
        if (!isAdmin) {
            theatreService.requireOwnedForOwner(screen.getTheatre().getId(), ownerId);
        }

        if (request.basePrice().signum() <= 0) {
            throw new BadRequestException("basePrice must be greater than zero.");
        }
        if (!request.startTime().isAfter(LocalDateTime.now())) {
            throw new BadRequestException("A show must be scheduled in the future.");
        }

        LocalDateTime end = request.startTime()
                .plusMinutes(movie.getDurationMinutes() + TURNAROUND_MINUTES);

        // A screen can only run one film at a time.
        for (Show existing : showRepository.findOverlapping(screen.getId(),
                request.startTime().minusMinutes(movie.getDurationMinutes() + TURNAROUND_MINUTES), end)) {
            if (existing.getStartTime().isBefore(end) && existing.getEndTime().isAfter(request.startTime())) {
                throw new BadRequestException("That screen is already busy between "
                        + existing.getStartTime() + " and " + existing.getEndTime() + ".");
            }
        }

        Show show = Show.builder()
                .screen(screen)
                .movie(movie)
                .startTime(request.startTime())
                .endTime(end)
                .basePrice(request.basePrice())
                .status(ShowStatus.SCHEDULED)
                .build();
        showRepository.save(show);

        List<Seat> seats = seatRepository.findActiveByScreen(screen.getId());
        if (seats.isEmpty()) {
            throw new BadRequestException("That screen has no seats configured yet.");
        }

        List<ShowSeat> grid = new ArrayList<>(seats.size());
        for (Seat seat : seats) {
            BigDecimal price = request.basePrice()
                    .multiply(seat.getPriceMultiplier())
                    .setScale(2, RoundingMode.HALF_UP);
            grid.add(ShowSeat.builder()
                    .show(show)
                    .seat(seat)
                    .status(ShowSeatStatus.AVAILABLE)
                    .price(price)
                    .build());
        }
        showSeatRepository.saveAll(grid);

        return toDto(show, 0, seats.size(),
                grid.stream().map(ShowSeat::getPrice).min(BigDecimal::compareTo).orElse(request.basePrice()),
                grid.stream().map(ShowSeat::getPrice).max(BigDecimal::compareTo).orElse(request.basePrice()));
    }

    @Transactional
    public ShowDto cancel(Long ownerId, Long showId, boolean isAdmin) {
        Show show = showRepository.findWithDetails(showId)
                .orElseThrow(() -> new NotFoundException("Show not found."));
        if (!isAdmin) {
            theatreService.requireOwnedForOwner(show.getScreen().getTheatre().getId(), ownerId);
        }
        if (!show.getStatus().equals(ShowStatus.SCHEDULED)) {
            throw new BadRequestException("Only scheduled shows can be cancelled.");
        }
        show.setStatus(ShowStatus.CANCELLED);
        showRepository.save(show);
        return toDto(show, 0, 0, null, null);
    }

    // ---- catalogue -------------------------------------------------------

    @Transactional(readOnly = true)
    public ShowDto get(Long showId) {
        Show show = requireShow(showId);
        return toDto(show, availableCount(showId), totalCount(showId), minPrice(showId), maxPrice(showId));
    }

    /** Shows for a movie on a given date, grouped per cinema for the picker UI. */
    @Transactional(readOnly = true)
    public List<ShowDto> forMovie(Long movieId, String date) {
        LocalDateTime day = parseDate(date);
        List<Show> shows = showRepository.findMovieShowsBetween(movieId, day, day.plusDays(1));
        return decorate(shows);
    }

    @Transactional(readOnly = true)
    public List<ShowDto> forTheatre(Long theatreId, String date) {
        LocalDateTime day = parseDate(date);
        List<Show> shows = showRepository.findTheatreShowsBetween(theatreId, day, day.plusDays(1),
                ShowStatus.SCHEDULED);
        return decorate(shows);
    }

    @Transactional(readOnly = true)
    public List<ShowDto> forTheatreRange(Long theatreId, LocalDateTime from, LocalDateTime to) {
        return decorate(showRepository.findForTheatreBetween(theatreId, from, to));
    }

    // ---- the live seat map ----------------------------------------------

    /**
     * Not transactional on purpose: each step below manages its own transaction, which
     * lets the expired-lock sweep commit independently of the reads that follow it.
     */
    public SeatMapResponse seatMap(Long showId) {
        // Free up anything whose countdown already ran out before we show it to anyone.
        seatLockService.sweepShow(showId);

        Show show = requireShow(showId);
        List<ShowSeat> grid = showSeatRepository.findGridWithSeats(showId);
        if (grid.isEmpty()) {
            throw new NotFoundException("This show has no seat map.");
        }

        Map<Long, SeatLock> locks = seatLockService.activeLocksFor(showId);
        Map<String, List<SeatMapSeat>> byRow = new LinkedHashMap<>();
        long available = 0, locked = 0, booked = 0;
        BigDecimal min = null, max = null;
        long nowEpoch = System.currentTimeMillis() / 1000;

        for (ShowSeat ss : grid) {
            Seat seat = ss.getSeat();
            ShowSeatStatus status = ss.getStatus();

            Integer secondsLeft = null;
            if (status == ShowSeatStatus.LOCKED) {
                SeatLock lock = locks.get(ss.getId());
                if (lock == null) {
                    // Lock row is gone (already swept) — present the seat as free.
                    status = ShowSeatStatus.AVAILABLE;
                } else {
                    secondsLeft = (int) Math.max(0, lock.getExpiresAt().getEpochSecond() - nowEpoch);
                }
            }

            switch (status) {
                case AVAILABLE -> available++;
                case LOCKED -> locked++;
                case BOOKED -> booked++;
                default -> { /* BLOCKED counts as neither */ }
            }

            BigDecimal price = ss.getPrice();
            min = (min == null || price.compareTo(min) < 0) ? price : min;
            max = (max == null || price.compareTo(max) > 0) ? price : max;

            byRow.computeIfAbsent(seat.getRowLabel(), k -> new ArrayList<>()).add(
                    new SeatMapSeat(ss.getId(), seat.getId(), seat.label(), seat.getRowLabel(),
                            seat.getSeatNumber(), seat.getSeatType().name(), price,
                            status.name(), secondsLeft));
        }

        List<SeatMapRow> rows = byRow.entrySet().stream()
                .map(e -> new SeatMapRow(e.getKey(), e.getValue()))
                .toList();

        Screen screen = show.getScreen();
        Theatre theatre = screen.getTheatre();

        return new SeatMapResponse(
                show.getId(),
                show.getMovie().getId(),
                show.getMovie().getTitle(),
                show.getMovie().getPosterUrl(),
                show.getStartTime(),
                show.getEndTime(),
                screen.getId(),
                screen.getName(),
                theatre.getId(),
                theatre.getName(),
                theatre.getCity(),
                theatre.getAddress(),
                screen.getAisleAfterSeat(),
                rows,
                grid.size(),
                available,
                locked,
                booked,
                min,
                max,
                java.time.Instant.now().toString());
    }

    // ---- helpers ---------------------------------------------------------

    public Show requireShow(Long showId) {
        return showRepository.findWithDetails(showId)
                .orElseThrow(() -> new NotFoundException("That show does not exist."));
    }

    private List<ShowDto> decorate(List<Show> shows) {
        if (shows.isEmpty()) {
            return List.of();
        }
        List<Long> ids = shows.stream().map(Show::getId).toList();
        Map<Long, long[]> counts = new HashMap<>();
        for (Object[] row : showSeatRepository.countByStatus(ids)) {
            counts.computeIfAbsent((Long) row[0], k -> new long[3]);
            String status = enumName(row[1]);
            long value = (Long) row[2];
            switch (status) {
                case "AVAILABLE" -> counts.get(row[0])[0] = value;
                case "LOCKED" -> counts.get(row[0])[1] = value;
                case "BOOKED" -> counts.get(row[0])[2] = value;
                default -> { }
            }
        }
        Map<Long, BigDecimal[]> ranges = new HashMap<>();
        for (Object[] row : showSeatRepository.priceRange(ids)) {
            ranges.put((Long) row[0], new BigDecimal[]{(BigDecimal) row[1], (BigDecimal) row[2]});
        }

        return shows.stream()
                .map(s -> {
                    long[] c = counts.getOrDefault(s.getId(), new long[3]);
                    BigDecimal[] r = ranges.get(s.getId());
                    return toDto(s, c[0], c[0] + c[1] + c[2],
                            r == null ? null : r[0], r == null ? null : r[1]);
                })
                .toList();
    }

    private ShowDto toDto(Show s, long available, long total, BigDecimal min, BigDecimal max) {
        Screen screen = s.getScreen();
        Theatre theatre = screen.getTheatre();
        Movie movie = s.getMovie();
        return new ShowDto(
                s.getId(),
                movie.getId(),
                movie.getTitle(),
                movie.getPosterUrl(),
                movie.getDurationMinutes(),
                screen.getId(),
                screen.getName(),
                theatre.getId(),
                theatre.getName(),
                theatre.getCity(),
                s.getStartTime(),
                s.getEndTime(),
                s.getBasePrice(),
                s.getStatus().name(),
                total,
                available,
                min,
                max);
    }

    private long availableCount(Long showId) {
        return showSeatRepository.countByStatus(List.of(showId)).stream()
                .filter(r -> "AVAILABLE".equals(enumName(r[1])))
                .mapToLong(r -> (Long) r[2])
                .sum();
    }

    private long totalCount(Long showId) {
        return showSeatRepository.countByStatus(List.of(showId)).stream()
                .mapToLong(r -> (Long) r[2])
                .sum();
    }

    /** Grouped projections hand back the entity's enum, not a String — normalise it. */
    private static String enumName(Object value) {
        return value instanceof Enum<?> e ? e.name() : String.valueOf(value);
    }

    private BigDecimal minPrice(Long showId) {
        BigDecimal[] r = range(showId);
        return r == null ? null : r[0];
    }

    private BigDecimal maxPrice(Long showId) {
        BigDecimal[] r = range(showId);
        return r == null ? null : r[1];
    }

    private BigDecimal[] range(Long showId) {
        List<Object[]> rows = showSeatRepository.priceRange(List.of(showId));
        return rows.isEmpty() ? null : new BigDecimal[]{(BigDecimal) rows.get(0)[1], (BigDecimal) rows.get(0)[2]};
    }

    private static LocalDateTime parseDate(String date) {
        if (date == null || date.isBlank()) {
            return LocalDateTime.now().toLocalDate().atStartOfDay();
        }
        try {
            return java.time.LocalDate.parse(date).atStartOfDay();
        } catch (java.time.format.DateTimeParseException ex) {
            throw new BadRequestException("date must be formatted as YYYY-MM-DD.");
        }
    }
}
