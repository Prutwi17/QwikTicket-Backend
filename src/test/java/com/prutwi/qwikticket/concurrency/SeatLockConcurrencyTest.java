package com.prutwi.qwikticket.concurrency;

import com.prutwi.qwikticket.service.SeatLockService;
import com.prutwi.qwikticket.support.AbstractDbTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Tests the lock layer the way a burst of impatient customers would: many threads, one
 * seat, one shared starting gun.
 *
 * <p>Each {@code acquire} runs in its own transaction, so this exercises the real
 * {@code SELECT ... FOR UPDATE} path plus the {@code UNIQUE(show_seat_id)} constraint on
 * {@code seat_locks} — not a mocked simulation of them.
 */
@SpringBootTest
class SeatLockConcurrencyTest extends AbstractDbTest {

    private static final int RACERS = 16;

    @Autowired
    private SeatLockService seatLockService;

    @Test
    @DisplayName("16 users racing for one seat: exactly one gets it")
    void onlyOneUserCanLockTheSameSeat() throws Exception {
        Fixture fx = oneSeatShow();
        Long showId = fx.show().getId();
        Long seatId = fx.seat().getId();

        ExecutorService pool = Executors.newFixedThreadPool(RACERS);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Integer>> results = new ArrayList<>();

        for (int i = 0; i < RACERS; i++) {
            results.add(pool.submit(() -> {
                start.await();
                try {
                    SeatLockService.AcquireResult result =
                            seatLockService.acquire(showId, List.of(seatId), null, null);
                    return result.accepted().size();
                } catch (RuntimeException ex) {
                    return 0;
                }
            }));
        }

        start.countDown();

        int totalAccepted = 0;
        for (Future<Integer> future : results) {
            totalAccepted += future.get(30, TimeUnit.SECONDS);
        }
        pool.shutdownNow();

        assertEquals(1, totalAccepted,
                "Exactly one caller may hold the seat; everyone else must be rejected");
        assertEquals(1, seatLockRepository.findByShowId(showId).size(),
                "Exactly one lock row must exist for this show's seat");
    }

    @Test
    @DisplayName("Seats held by an unexpired lock are refused to a different caller")
    void heldSeatIsRefusedToAnotherUser() {
        Fixture fx = oneSeatShow();

        SeatLockService.AcquireResult first =
                seatLockService.acquire(fx.show().getId(), List.of(fx.seat().getId()), null, null);
        assertEquals(1, first.accepted().size());

        SeatLockService.AcquireResult second =
                seatLockService.acquire(fx.show().getId(), List.of(fx.seat().getId()), null, null);

        assertTrue(second.accepted().isEmpty(), "The second caller must get nothing");
        assertEquals(1, second.rejected().size());
        assertEquals("Held by another user", second.rejected().get(0).reason());
    }

    @Test
    @DisplayName("Reusing your own token renews the hold instead of failing")
    void ownTokenRenews() {
        Fixture fx = oneSeatShow();

        SeatLockService.AcquireResult first =
                seatLockService.acquire(fx.show().getId(), List.of(fx.seat().getId()), null, null);

        SeatLockService.AcquireResult renewed = seatLockService.acquire(
                fx.show().getId(), List.of(fx.seat().getId()), first.lockToken(), null);

        assertEquals(1, renewed.accepted().size(), "Re-owning your own seat must succeed");
        assertEquals(first.lockToken(), renewed.lockToken(), "The token must be preserved");
        assertTrue(renewed.expiresAt().isAfter(first.expiresAt().minusSeconds(1)),
                "The countdown must be pushed forward");
    }

    @Test
    @DisplayName("Releasing a token puts the seat back in the pool")
    void releaseFreesTheSeat() {
        Fixture fx = oneSeatShow();

        SeatLockService.AcquireResult held =
                seatLockService.acquire(fx.show().getId(), List.of(fx.seat().getId()), null, null);
        assertEquals(1, held.accepted().size());

        assertEquals(1, seatLockService.releaseByToken(held.lockToken()));
        assertEquals(0, seatLockRepository.count());

        SeatLockService.AcquireResult again =
                seatLockService.acquire(fx.show().getId(), List.of(fx.seat().getId()), null, null);
        assertEquals(1, again.accepted().size(), "A released seat must be immediately re-lockable");
    }

    @Test
    @DisplayName("Held seats appear as LOCKED in the seat map with a countdown")
    void seatMapReflectsTheHold() {
        Fixture fx = oneSeatShow();

        seatLockService.acquire(fx.show().getId(), List.of(fx.seat().getId()), null, null);

        var map = showServiceSeatMap(fx.show().getId());
        assertEquals(1, map.lockedSeats());
        assertEquals(0, map.availableSeats());

        var seat = map.rows().get(0).seats().get(0);
        assertEquals("LOCKED", seat.status());
        assertNotNull(seat.secondsUntilFree(), "A held seat must expose its countdown");
        assertTrue(seat.secondsUntilFree() > 0);
    }

    // injected through the show service to keep the fixture focused on locking
    @Autowired
    private com.prutwi.qwikticket.service.ShowService showService;

    private com.prutwi.qwikticket.dto.ShowDtos.SeatMapResponse showServiceSeatMap(Long showId) {
        return showService.seatMap(showId);
    }
}
