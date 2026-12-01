package com.prutwi.qwikticket.service;

import com.prutwi.qwikticket.common.BadRequestException;
import com.prutwi.qwikticket.common.ForbiddenException;
import com.prutwi.qwikticket.common.NotFoundException;
import com.prutwi.qwikticket.domain.*;
import com.prutwi.qwikticket.dto.TheatreDtos.*;
import com.prutwi.qwikticket.repository.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

/**
 * Theatre catalogue plus the owner-facing configuration surface: creating a cinema,
 * declaring an auditorium's rows, and setting the pricing/cancellation policy that every
 * quote is computed from.
 */
@Service
public class TheatreService {

    private final TheatreRepository theatreRepository;
    private final ScreenRepository screenRepository;
    private final SeatRepository seatRepository;
    private final ShowRepository showRepository;
    private final UserRepository userRepository;

    public TheatreService(TheatreRepository theatreRepository,
                          ScreenRepository screenRepository,
                          SeatRepository seatRepository,
                          ShowRepository showRepository,
                          UserRepository userRepository) {
        this.theatreRepository = theatreRepository;
        this.screenRepository = screenRepository;
        this.seatRepository = seatRepository;
        this.showRepository = showRepository;
        this.userRepository = userRepository;
    }

    // ---- public catalogue ------------------------------------------------

    @Transactional(readOnly = true)
    public List<TheatreDto> listApproved(String city) {
        List<Theatre> theatres = (city == null || city.isBlank())
                ? theatreRepository.findAllApproved()
                : theatreRepository.findApprovedByCity(city.trim());
        return theatres.stream().map(this::toDto).toList();
    }

    @Transactional(readOnly = true)
    public List<String> cities() {
        return theatreRepository.findCitiesWithActiveTheatres();
    }

    @Transactional(readOnly = true)
    public TheatreDto get(Long id) {
        return toDto(require(id));
    }

    @Transactional(readOnly = true)
    public List<ScreenDto> screens(Long theatreId) {
        require(theatreId);
        return screenRepository.findByTheatreIdAndActiveTrue(theatreId).stream()
                .map(this::toScreenDto)
                .toList();
    }

    // ---- owner management ------------------------------------------------

    @Transactional
    public TheatreDto create(Long ownerId, CreateTheatreRequest request) {
        User owner = userRepository.findById(ownerId)
                .orElseThrow(() -> new NotFoundException("Owner account not found."));

        Theatre theatre = Theatre.builder()
                .owner(owner)
                .name(request.name().trim())
                .description(trimToNull(request.description()))
                .city(request.city().trim())
                .address(request.address().trim())
                .latitude(request.latitude())
                .longitude(request.longitude())
                .phone(trimToNull(request.phone()))
                .status(TheatreStatus.PENDING)
                .build();

        theatreRepository.save(theatre);
        return toDto(theatre);
    }

    @Transactional
    public TheatreDto update(Long ownerId, Long theatreId, UpdateTheatreRequest request, boolean isAdmin) {
        Theatre theatre = requireOwned(theatreId, ownerId, isAdmin);

        if (request.name() != null && !request.name().isBlank()) theatre.setName(request.name().trim());
        if (request.description() != null) theatre.setDescription(trimToNull(request.description()));
        if (request.city() != null && !request.city().isBlank()) theatre.setCity(request.city().trim());
        if (request.address() != null && !request.address().isBlank()) theatre.setAddress(request.address().trim());
        if (request.latitude() != null) theatre.setLatitude(request.latitude());
        if (request.longitude() != null) theatre.setLongitude(request.longitude());
        if (request.phone() != null) theatre.setPhone(trimToNull(request.phone()));

        // Only an admin can move a theatre through its approval workflow.
        if (isAdmin && request.status() != null) {
            theatre.setStatus(parseStatus(request.status()));
        }
        theatreRepository.save(theatre);
        return toDto(theatre);
    }

    @Transactional
    public TheatreDto updatePolicy(Long ownerId, Long theatreId, PricingPolicyRequest request, boolean isAdmin) {
        Theatre theatre = requireOwned(theatreId, ownerId, isAdmin);

        if (request.convenienceFeePerTicket() != null) {
            requireNonNegative(request.convenienceFeePerTicket(), "convenienceFeePerTicket");
            theatre.setConvenienceFeePerTicket(request.convenienceFeePerTicket());
        }
        if (request.convenienceFeePct() != null) {
            requireNonNegative(request.convenienceFeePct(), "convenienceFeePct");
            theatre.setConvenienceFeePct(request.convenienceFeePct());
        }
        if (request.taxPct() != null) {
            requireNonNegative(request.taxPct(), "taxPct");
            theatre.setTaxPct(request.taxPct());
        }
        if (request.cancellationCutoffMinutes() != null) {
            if (request.cancellationCutoffMinutes() < 0) {
                throw new BadRequestException("cancellationCutoffMinutes cannot be negative.");
            }
            theatre.setCancellationCutoffMinutes(request.cancellationCutoffMinutes());
        }
        if (request.cancellationFeePct() != null) {
            requireNonNegative(request.cancellationFeePct(), "cancellationFeePct");
            theatre.setCancellationFeePct(request.cancellationFeePct());
        }
        theatreRepository.save(theatre);
        return toDto(theatre);
    }

    // ---- screens ---------------------------------------------------------

    /**
     * Declares an auditorium and materialises its physical seats in one shot, so an owner
     * can stand up a working hall without a second configuration step.
     */
    @Transactional
    public ScreenDto createScreen(Long ownerId, Long theatreId, CreateScreenRequest request, boolean isAdmin) {
        Theatre theatre = requireOwned(theatreId, ownerId, isAdmin);

        List<String> rows = request.rowLabels().stream()
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .toList();
        List<String> types = request.rowTypes().stream()
                .map(String::trim)
                .map(String::toUpperCase)
                .toList();

        if (rows.isEmpty()) {
            throw new BadRequestException("A screen needs at least one row.");
        }
        if (request.seatsPerRow() < 1 || request.seatsPerRow() > 60) {
            throw new BadRequestException("seatsPerRow must be between 1 and 60.");
        }
        if (types.size() != 1 && types.size() != rows.size()) {
            throw new BadRequestException("Provide either one seat type for the whole screen, or one per row.");
        }
        if (screenRepository.findByTheatreIdAndNameIgnoreCase(theatreId, request.name().trim()).isPresent()) {
            throw new BadRequestException("A screen named '" + request.name().trim() + "' already exists here.");
        }

        Screen screen = Screen.builder()
                .theatre(theatre)
                .name(request.name().trim())
                .rowLabels(String.join(",", rows))
                .rowTypes(String.join(",", types))
                .seatsPerRow(request.seatsPerRow())
                .aisleAfterSeat(request.aisleAfterSeat())
                .active(true)
                .build();
        screenRepository.save(screen);

        List<Seat> seats = new ArrayList<>();
        for (int r = 0; r < rows.size(); r++) {
            String rowType = types.size() == 1 ? types.get(0) : types.get(r);
            SeatType seatType = parseSeatType(rowType);
            for (int n = 1; n <= request.seatsPerRow(); n++) {
                seats.add(Seat.builder()
                        .screen(screen)
                        .rowLabel(rows.get(r))
                        .seatNumber(n)
                        .seatType(seatType)
                        .priceMultiplier(BigDecimal.valueOf(seatType.defaultMultiplier()))
                        .status("ACTIVE")
                        .build());
            }
        }
        seatRepository.saveAll(seats);

        return new ScreenDto(screen.getId(), screen.getName(), rows,
                types.size() == 1 ? rows.stream().map(x -> types.get(0)).toList() : types,
                screen.getSeatsPerRow(), screen.getAisleAfterSeat(), seats.size());
    }

    @Transactional(readOnly = true)
    public List<TheatreDto> listForOwner(Long ownerId) {
        return theatreRepository.findByOwnerId(ownerId).stream().map(this::toDto).toList();
    }

    @Transactional(readOnly = true)
    public List<TheatreDto> listPending() {
        return theatreRepository.findByStatus(TheatreStatus.PENDING).stream().map(this::toDto).toList();
    }

    @Transactional
    public TheatreDto decide(Long theatreId, boolean approve) {
        Theatre theatre = require(theatreId);
        theatre.setStatus(approve ? TheatreStatus.APPROVED : TheatreStatus.REJECTED);
        theatreRepository.save(theatre);
        return toDto(theatre);
    }

    // ---- helpers ---------------------------------------------------------

    public Theatre require(Long id) {
        return theatreRepository.findById(id)
                .orElseThrow(() -> new NotFoundException("Theatre not found."));
    }

    public Theatre requireApproved(Long id) {
        Theatre theatre = require(id);
        if (theatre.getStatus() != TheatreStatus.APPROVED) {
            throw new NotFoundException("That cinema is not currently open for booking.");
        }
        return theatre;
    }

    /** Ownership check — an owner can only ever touch their own theatres. */
    private Theatre requireOwned(Long theatreId, Long ownerId, boolean isAdmin) {
        Theatre theatre = require(theatreId);
        if (isAdmin) {
            return theatre;
        }
        return requireOwnedForOwner(theatreId, ownerId);
    }

    /** Public ownership check used by the show service as well. */
    public Theatre requireOwnedForOwner(Long theatreId, Long ownerId) {
        Theatre theatre = require(theatreId);
        if (theatre.getOwner() == null || !theatre.getOwner().getId().equals(ownerId)) {
            throw new ForbiddenException("You do not manage that cinema.");
        }
        return theatre;
    }

    private TheatreDto toDto(Theatre t) {
        long screens = screenRepository.findByTheatreId(t.getId()).size();
        return new TheatreDto(
                t.getId(), t.getName(), t.getDescription(), t.getCity(), t.getAddress(),
                t.getLatitude(), t.getLongitude(), t.getPhone(), t.getStatus().name(),
                t.getOwner() != null ? t.getOwner().getFullName() : null,
                (int) screens,
                t.getConvenienceFeePerTicket(), t.getConvenienceFeePct(), t.getTaxPct(),
                t.getCancellationCutoffMinutes(), t.getCancellationFeePct());
    }

    private ScreenDto toScreenDto(Screen s) {
        List<String> rows = List.of(s.rowLabelArray());
        List<String> declared = List.of(s.rowTypeArray());
        List<String> types = declared.size() == 1
                ? rows.stream().map(x -> declared.get(0)).toList()
                : declared;
        long count = seatRepository.countActiveByScreen(s.getId());
        return new ScreenDto(s.getId(), s.getName(), rows, types, s.getSeatsPerRow(),
                s.getAisleAfterSeat(), (int) count);
    }

    private static SeatType parseSeatType(String raw) {
        try {
            return SeatType.valueOf(raw);
        } catch (IllegalArgumentException ex) {
            throw new BadRequestException("Unknown seat type '" + raw + "'. Use STANDARD, PREMIUM or RECLINER.");
        }
    }

    private static TheatreStatus parseStatus(String raw) {
        try {
            return TheatreStatus.valueOf(raw.trim().toUpperCase());
        } catch (IllegalArgumentException ex) {
            throw new BadRequestException("Unknown theatre status '" + raw + "'.");
        }
    }

    private static void requireNonNegative(BigDecimal value, String field) {
        if (value.signum() < 0) {
            throw new BadRequestException(field + " cannot be negative.");
        }
    }

    private static String trimToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
