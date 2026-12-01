package com.prutwi.qwikticket.concurrency;

import com.prutwi.qwikticket.domain.SeatReservation;
import com.prutwi.qwikticket.support.AbstractDbTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The headline claim of this project, tested at the layer that actually enforces it.
 *
 * <p>Twenty threads race to reserve the same seat, each in its own transaction, starting
 * from a shared latch so they really do contend. Exactly one must win.
 *
 * <p>This is not testing application logic — it is testing that the
 * {@code UNIQUE(show_seat_id)} index on {@code seat_reservations} does what it promises.
 * If someone ever relaxes that constraint, this test fails.
 */
@SpringBootTest
class SeatReservationConcurrencyTest extends AbstractDbTest {

    private static final int RACERS = 20;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Test
    @DisplayName("20 concurrent reservations for one seat: exactly 1 succeeds")
    void onlyOneTransactionCanReserveTheSameSeat() throws Exception {
        Fixture fx = oneSeatShow();
        Long showSeatId = fx.showSeat().getId();

        TransactionTemplate tx = new TransactionTemplate(transactionManager);
        tx.setPropagationBehavior(TransactionTemplate.PROPAGATION_REQUIRES_NEW);

        ExecutorService pool = Executors.newFixedThreadPool(RACERS);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Boolean>> results = new ArrayList<>();

        for (int i = 0; i < RACERS; i++) {
            results.add(pool.submit(() -> {
                start.await();
                try {
                    return tx.execute(status -> {
                        seatReservationRepository.save(SeatReservation.builder()
                                .showSeat(showSeatRepository.findById(showSeatId).orElseThrow())
                                .booking(bookingRepository.save(
                                        com.prutwi.qwikticket.domain.Booking.builder()
                                                .bookingRef("REF-" + Thread.currentThread().getId())
                                                .user(fx.user())
                                                .show(fx.show())
                                                .theatre(fx.theatre())
                                                .lockToken("token-" + Thread.currentThread().getId())
                                                .seatsCount(1)
                                                .ticketSubtotal(java.math.BigDecimal.TEN)
                                                .convenienceFee(java.math.BigDecimal.ZERO)
                                                .taxAmount(java.math.BigDecimal.ZERO)
                                                .totalAmount(java.math.BigDecimal.TEN)
                                                .holdExpiresAt(java.time.Instant.now().plusSeconds(300))
                                                .build()))
                                .build());
                        return true;
                    }) == Boolean.TRUE;
                } catch (RuntimeException ex) {
                    // Lost the race: unique index rejected the insert, or the row lock
                    // serialised us behind the winner. Both are correct outcomes.
                    return false;
                }
            }));
        }

        start.countDown();

        int winners = 0;
        for (Future<Boolean> future : results) {
            if (Boolean.TRUE.equals(future.get(30, TimeUnit.SECONDS))) {
                winners++;
            }
        }
        pool.shutdownNow();

        assertEquals(1, winners,
                "Exactly one transaction must win the seat — the unique index is the guarantee");
        assertEquals(1, seatReservationRepository.count());
    }

    @Test
    @DisplayName("A seat can be reserved again once its booking releases it")
    void seatIsFreeAgainAfterRelease() {
        Fixture fx = oneSeatShow();
        Long showSeatId = fx.showSeat().getId();

        TransactionTemplate tx = new TransactionTemplate(transactionManager);

        // One booking of our own — deliberately not looked up by findAll(), because the
        // shared test database also contains bookings created by other test methods.
        var booking = bookingRepository.save(com.prutwi.qwikticket.domain.Booking.builder()
                // booking_ref is VARCHAR(24) — keep the generated ref inside that.
                .bookingRef("REL-" + java.util.UUID.randomUUID().toString().replace("-", "").substring(0, 16))
                .user(fx.user())
                .show(fx.show())
                .theatre(fx.theatre())
                .lockToken("t")
                .seatsCount(1)
                .ticketSubtotal(java.math.BigDecimal.TEN)
                .convenienceFee(java.math.BigDecimal.ZERO)
                .taxAmount(java.math.BigDecimal.ZERO)
                .totalAmount(java.math.BigDecimal.TEN)
                .holdExpiresAt(java.time.Instant.now().plusSeconds(300))
                .build());
        Long bookingId = booking.getId();

        tx.executeWithoutResult(status -> seatReservationRepository.save(SeatReservation.builder()
                .showSeat(showSeatRepository.findById(showSeatId).orElseThrow())
                .booking(booking)
                .build()));

        assertThrows(RuntimeException.class, () -> tx.executeWithoutResult(
                status -> seatReservationRepository.save(SeatReservation.builder()
                        .showSeat(showSeatRepository.findById(showSeatId).orElseThrow())
                        .booking(booking)
                        .build())),
                "A second reservation must be rejected while the first exists");

        tx.executeWithoutResult(status -> seatReservationRepository.deleteForBooking(bookingId));

        tx.executeWithoutResult(status -> seatReservationRepository.save(SeatReservation.builder()
                .showSeat(showSeatRepository.findById(showSeatId).orElseThrow())
                .booking(booking)
                .build()));

        assertEquals(1, seatReservationRepository.findByShowSeatIdIn(List.of(showSeatId)).size(),
                "After release the seat must be sellable again");
    }
}
