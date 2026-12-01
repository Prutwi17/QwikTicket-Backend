package com.prutwi.qwikticket.domain;

/**
 * Lifecycle of a single seat inside a single show.
 *
 * <pre>
 *  AVAILABLE --lock--> LOCKED --confirm--> BOOKED
 *      ^                 |                     |
 *      +---- unlock -----+                     |
 *      ^                 |                     |
 *      +---- expiry -----+                     |
 *      ^                 |                     |
 *      +---- cancel ------+--------------------+
 * </pre>
 */
public enum ShowSeatStatus {
    AVAILABLE, LOCKED, BOOKED, BLOCKED
}
