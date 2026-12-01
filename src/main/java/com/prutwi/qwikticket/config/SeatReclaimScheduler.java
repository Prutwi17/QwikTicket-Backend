package com.prutwi.qwikticket.config;

import com.prutwi.qwikticket.service.BookingService;
import com.prutwi.qwikticket.service.SeatLockService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Reclaims seats from customers who never finished paying.
 *
 * <p>Without this a browser tab closed mid-checkout would hold seats forever. The sweep
 * runs on a short interval so a released seat becomes sellable within seconds, which is
 * also what keeps the "real-time availability" promise honest.
 */
@Component
public class SeatReclaimScheduler {

    private static final Logger log = LoggerFactory.getLogger(SeatReclaimScheduler.class);

    private final BookingService bookingService;
    private final SeatLockService seatLockService;

    public SeatReclaimScheduler(BookingService bookingService, SeatLockService seatLockService) {
        this.bookingService = bookingService;
        this.seatLockService = seatLockService;
    }

    @Scheduled(fixedDelayString = "${qwikticket.booking.cleanup-interval-ms:15000}")
    public void reclaim() {
        try {
            int expiredBookings = bookingService.expireHolds();
            int releasedLocks = seatLockService.sweepAll();
            if (expiredBookings > 0 || releasedLocks > 0) {
                log.info("Seat reclaim: {} booking(s) expired, {} lock(s) released",
                        expiredBookings, releasedLocks);
            }
        } catch (Exception ex) {
            log.warn("Seat reclaim sweep failed: {}", ex.getMessage());
        }
    }
}
