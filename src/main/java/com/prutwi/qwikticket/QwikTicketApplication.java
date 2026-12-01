package com.prutwi.qwikticket;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * QwikTicket — a movie/theatre ticket booking platform built to demonstrate how a
 * real-world backend problem (concurrent seat booking) is solved in Java + Spring Boot.
 *
 * <p>Concurrency strategy, in layers:
 * <ol>
 *   <li><b>Seat lock (optimistic-ish, DB-enforced)</b> — a {@code seat_locks} row with a
 *       {@code UNIQUE(show_seat_id)} constraint. Two users racing for the same seat cannot
 *       both insert; the loser gets a constraint violation, not a double booking.</li>
 *   <li><b>Pessimistic row lock</b> — every multi-seat operation first does
 *       {@code SELECT ... FOR UPDATE} over {@code show_seats} in a deterministic
 *       ({@code ORDER BY seat_id}) order, so concurrent bookers serialize without deadlocks.</li>
 *   <li><b>Structural safety net</b> — {@code booking_items.show_seat_id} is {@code UNIQUE},
 *       so even if layers 1 and 2 were somehow bypassed the database refuses to let a seat
 *       belong to two confirmed bookings.</li>
 * </ol>
 */
@SpringBootApplication
@ConfigurationPropertiesScan
@EnableScheduling
public class QwikTicketApplication {

    public static void main(String[] args) {
        SpringApplication.run(QwikTicketApplication.class, args);
    }
}
