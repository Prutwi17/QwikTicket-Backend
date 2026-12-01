package com.prutwi.qwikticket.service;

import com.prutwi.qwikticket.common.AfterCommit;
import com.prutwi.qwikticket.common.BadRequestException;
import com.prutwi.qwikticket.common.NotFoundException;
import com.prutwi.qwikticket.config.AppProperties;
import com.prutwi.qwikticket.domain.*;
import com.prutwi.qwikticket.dto.ShowDtos.RejectedSeat;
import com.prutwi.qwikticket.realtime.SeatEventPublisher;
import com.prutwi.qwikticket.repository.SeatLockRepository;
import com.prutwi.qwikticket.repository.ShowRepository;
import com.prutwi.qwikticket.repository.ShowSeatRepository;
import com.prutwi.qwikticket.repository.UserRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.*;

/**
 * Temporary seat holding — the "5 minute lock" that stops two customers buying the same
 * chair.
 *
 * <p><b>Why this is not just an {@code if} statement.</b> Checking availability and then
 * writing is the classic race: two requests both read "available", both decide to proceed,
 * and both commit. Here the decision is made by the database, in two independent places:
 *
 * <ol>
 *   <li>Every acquisition runs inside {@code SELECT ... FOR UPDATE} over the {@code show_seats}
 *       rows, ordered by {@code seat_id}. Concurrent bookers therefore queue instead of
 *       interleaving, and the deterministic order prevents deadlock.</li>
 *   <li>The {@code seat_locks} table has {@code UNIQUE(show_seat_id)}. Even if two
 *       transactions somehow reached the insert simultaneously, only one can win; the other
 *       gets a constraint violation and rolls back.</li>
 * </ol>
 */
@Service
public class SeatLockService {

    private final ShowRepository showRepository;
    private final ShowSeatRepository showSeatRepository;
    private final SeatLockRepository seatLockRepository;
    private final UserRepository userRepository;
    private final SeatEventPublisher publisher;
    private final AppProperties props;

    public SeatLockService(ShowRepository showRepository,
                           ShowSeatRepository showSeatRepository,
                           SeatLockRepository seatLockRepository,
                           UserRepository userRepository,
                           SeatEventPublisher publisher,
                           AppProperties props) {
        this.showRepository = showRepository;
        this.showSeatRepository = showSeatRepository;
        this.seatLockRepository = seatLockRepository;
        this.userRepository = userRepository;
        this.publisher = publisher;
        this.props = props;
    }

    public record AcquireResult(String lockToken, Instant expiresAt, long secondsRemaining,
                                List<ShowSeat> accepted, List<RejectedSeat> rejected) {
    }

    /**
     * Acquires (or renews) a hold on the requested seats.
     *
     * <p>All-or-nothing would be hostile UX — one taken seat would bounce the whole
     * selection — so this accepts what it can and reports precisely what it could not,
     * letting the UI drop just the contested seats and carry on.
     */
    @Transactional
    public AcquireResult acquire(Long showId, List<Long> seatIds, String existingToken, Long userId) {
        Show show = showRepository.findWithDetails(showId)
                .orElseThrow(() -> new NotFoundException("That show does not exist."));
        validateShowIsOpen(show);

        List<Long> wanted = seatIds.stream().filter(Objects::nonNull).distinct().sorted().toList();
        if (wanted.isEmpty()) {
            throw new BadRequestException("Pick at least one seat.");
        }
        if (wanted.size() > props.booking().maxSeatsPerBooking()) {
            throw new BadRequestException("You can hold at most " + props.booking().maxSeatsPerBooking()
                    + " seats at a time.");
        }

        String token = (existingToken == null || existingToken.isBlank())
                ? UUID.randomUUID().toString()
                : existingToken.trim();

        Instant now = Instant.now();
        Instant expiresAt = now.plus(props.booking().lockTtlSeconds(), ChronoUnit.SECONDS);

        // ---- the row lock: this is where concurrent bookers are serialised ----------
        List<ShowSeat> rows = showSeatRepository.lockForUpdate(showId, wanted);
        if (rows.size() != wanted.size()) {
            throw new BadRequestException("Some of those seats no longer exist. Please refresh the seat map.");
        }
        // Touch the proxies while the transaction (and the row locks) are still open, so
        // the seat labels are resident by the time the after-commit event fires.
        for (ShowSeat row : rows) {
            row.getSeat().label();
            row.getShow().getId();
        }

        Map<Long, SeatLock> existingLocks = new HashMap<>();
        for (SeatLock lock : seatLockRepository.findByShowSeatIdIn(
                rows.stream().map(ShowSeat::getId).toList())) {
            existingLocks.put(lock.getShowSeat().getId(), lock);
        }

        User user = (userId == null) ? null
                : userRepository.findById(userId).orElse(null);

        List<ShowSeat> accepted = new ArrayList<>();
        List<RejectedSeat> rejected = new ArrayList<>();
        List<SeatLock> freshLocks = new ArrayList<>();

        for (ShowSeat row : rows) {
            SeatLock current = existingLocks.get(row.getId());
            switch (row.getStatus()) {
                case BOOKED -> rejected.add(new RejectedSeat(
                        row.getSeat().getId(), row.getSeat().label(), "Already booked"));
                case BLOCKED -> rejected.add(new RejectedSeat(
                        row.getSeat().getId(), row.getSeat().label(), "Not available"));

                case LOCKED -> {
                    if (current == null) {
                        // Row says LOCKED but no lock row exists — recoverable inconsistency.
                        take(row, null, token, user, expiresAt, accepted, freshLocks);
                    } else if (current.getLockToken().equals(token)) {
                        // Our own hold: refresh the countdown.
                        current.setExpiresAt(expiresAt);
                        if (current.getUser() == null && user != null) {
                            current.setUser(user);
                        }
                        freshLocks.add(current);
                        accepted.add(row);
                    } else if (current.isExpired(now)) {
                        // Whoever held it walked away without paying — take it over in
                        // place, which avoids a delete+insert racing the unique index.
                        current.setLockToken(token);
                        current.setExpiresAt(expiresAt);
                        current.setUser(user);
                        freshLocks.add(current);
                        accepted.add(row);
                    } else {
                        rejected.add(new RejectedSeat(
                                row.getSeat().getId(), row.getSeat().label(),
                                "Held by another user"));
                    }
                }

                case AVAILABLE -> take(row, current, token, user, expiresAt, accepted, freshLocks);
            }
        }

        if (!freshLocks.isEmpty()) {
            seatLockRepository.saveAll(freshLocks);
        }
        if (!accepted.isEmpty()) {
            Instant stamp = Instant.now();
            for (ShowSeat row : accepted) {
                row.setStatus(ShowSeatStatus.LOCKED);
                row.setUpdatedAt(stamp);
            }
            showSeatRepository.saveAll(accepted);
        }

        if (!accepted.isEmpty()) {
            List<ShowSeat> changed = List.copyOf(accepted);
            AfterCommit.run(() -> publisher.seatsChanged(showId, changed, "LOCK"));
        }

        return new AcquireResult(token, expiresAt,
                Math.max(0, expiresAt.getEpochSecond() - now.getEpochSecond()),
                accepted, rejected);
    }

    /** Gives every seat held by {@code token} back to the pool. */
    @Transactional
    public int releaseByToken(String token) {
        if (token == null || token.isBlank()) {
            return 0;
        }
        List<SeatLock> locks = seatLockRepository.findWithShowSeatByToken(token.trim());
        if (locks.isEmpty()) {
            return 0;
        }
        return release(locks, "UNLOCK");
    }

    /** Called when a booking is confirmed or expires: the token's hold is consumed. */
    @Transactional
    public int consumeByToken(String token) {
        return releaseByToken(token);
    }

    /**
     * Releases the hold for a single show. Runs before the seat map is served so a
     * customer never sees a seat as "taken" by someone whose timer already ran out.
     */
    @Transactional
    public int sweepShow(Long showId) {
        List<SeatLock> expired = seatLockRepository.findExpiredForShow(showId, Instant.now());
        return expired.isEmpty() ? 0 : release(expired, "EXPIRED");
    }

    /** Periodic global sweep driven by the scheduler. */
    @Transactional
    public int sweepAll() {
        List<SeatLock> expired = seatLockRepository.findExpired(Instant.now());
        return expired.isEmpty() ? 0 : release(expired, "EXPIRED");
    }

    /** Everything currently held for a show — used by the seat map. */
    @Transactional(readOnly = true)
    public Map<Long, SeatLock> activeLocksFor(Long showId) {
        Map<Long, SeatLock> result = new HashMap<>();
        Instant now = Instant.now();
        for (SeatLock lock : seatLockRepository.findWithSeatsForShow(showId)) {
            if (!lock.isExpired(now)) {
                result.put(lock.getShowSeat().getId(), lock);
            }
        }
        return result;
    }

    @Transactional(readOnly = true)
    public SeatLock findByToken(String token) {
        return seatLockRepository.findWithShowSeatByToken(token).stream()
                .filter(l -> l.getLockToken().equals(token))
                .findFirst()
                .orElseThrow(() -> new BadRequestException("That seat hold has expired. Please select again."));
    }

    // ---- internals -------------------------------------------------------

    private void take(ShowSeat row, SeatLock current, String token, User user, Instant expiresAt,
                      List<ShowSeat> accepted, List<SeatLock> freshLocks) {
        SeatLock lock;
        if (current != null) {
            // Reuse the existing row rather than delete+insert, so the unique index on
            // show_seat_id is never asked to accept two rows for the same seat.
            current.setLockToken(token);
            current.setExpiresAt(expiresAt);
            current.setUser(user);
            lock = current;
        } else {
            lock = SeatLock.builder()
                    .showSeat(row)
                    .showId(row.getShow().getId())
                    .seatId(row.getSeat().getId())
                    .lockToken(token)
                    .user(user)
                    .expiresAt(expiresAt)
                    .build();
        }
        freshLocks.add(lock);
        accepted.add(row);
    }

    private int release(List<SeatLock> locks, String action) {
        List<ShowSeat> changed = new ArrayList<>();
        List<SeatLock> toDelete = new ArrayList<>();

        for (SeatLock lock : locks) {
            ShowSeat row = lock.getShowSeat();
            if (row.getStatus() == ShowSeatStatus.LOCKED) {
                row.setStatus(ShowSeatStatus.AVAILABLE);
                row.setUpdatedAt(Instant.now());
                changed.add(row);
            }
            toDelete.add(lock);
        }

        seatLockRepository.deleteAll(toDelete);
        if (!changed.isEmpty()) {
            showSeatRepository.saveAll(changed);
            Long showId = changed.get(0).getShow().getId();
            List<ShowSeat> snapshot = List.copyOf(changed);
            AfterCommit.run(() -> publisher.seatsChanged(showId, snapshot, action));
        }
        return changed.size();
    }

    void validateShowIsOpen(Show show) {
        if (show.getStatus() != ShowStatus.SCHEDULED) {
            throw new BadRequestException("This show is no longer open for booking.");
        }
        if (!show.getStartTime().isAfter(java.time.LocalDateTime.now())) {
            throw new BadRequestException("This show has already started.");
        }
    }

    public long ttlSeconds() {
        return props.booking().lockTtlSeconds();
    }
}
