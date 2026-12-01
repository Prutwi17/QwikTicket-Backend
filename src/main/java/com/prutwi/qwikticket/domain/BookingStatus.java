package com.prutwi.qwikticket.domain;

public enum BookingStatus {
    /** Seats are held; payment has not been captured yet. */
    PENDING_PAYMENT,
    /** Payment succeeded, tickets issued. */
    CONFIRMED,
    CANCELLED,
    /** The hold timer ran out before payment; seats were released. */
    EXPIRED,
    PAYMENT_FAILED
}
