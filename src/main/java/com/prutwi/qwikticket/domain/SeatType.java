package com.prutwi.qwikticket.domain;

/** Pricing zone for a seat. The multiplier applies to the show's base price. */
public enum SeatType {
    STANDARD(1.00), PREMIUM(1.50), RECLINER(2.00);

    private final double defaultMultiplier;

    SeatType(double defaultMultiplier) {
        this.defaultMultiplier = defaultMultiplier;
    }

    public double defaultMultiplier() {
        return defaultMultiplier;
    }
}
