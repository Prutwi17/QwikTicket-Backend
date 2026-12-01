package com.prutwi.qwikticket.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Typed binding for everything under the {@code qwikticket.} prefix in application.yml,
 * so tunables (lock TTL, hold TTL, seat limits) are injectable and overridable per
 * environment instead of being scattered through the code as magic numbers.
 */
@ConfigurationProperties(prefix = "qwikticket")
public record AppProperties(Jwt jwt, Booking booking, Cors cors, Razorpay razorpay) {

    public record Jwt(String secret, long accessTokenTtlMinutes, long refreshTokenTtlDays) {
    }

    /**
     * @param lockTtlSeconds     how long a seat stays locked while someone is paying
     * @param holdTtlSeconds     how long a PENDING_PAYMENT booking keeps its seats
     * @param cleanupIntervalMs  how often expired locks are swept
     * @param maxSeatsPerBooking upper bound so one request can't lock the whole auditorium
     */
    public record Booking(long lockTtlSeconds, long holdTtlSeconds, long cleanupIntervalMs,
                          int maxSeatsPerBooking) {
    }

    public record Cors(String allowedOrigins) {
    }

    /**
     * Razorpay checkout credentials. Both blank → the gateway is off and the API
     * reports {@code razorpayConfigured=false} so the client falls back to the
     * demo gateway. The key id is public by design (it ships to the browser);
     * the key secret never leaves the server.
     */
    public record Razorpay(String keyId, String keySecret) {

        public boolean configured() {
            return keyId != null && !keyId.isBlank() && keySecret != null && !keySecret.isBlank();
        }
    }
}
