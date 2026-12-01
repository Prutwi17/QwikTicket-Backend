package com.prutwi.qwikticket.realtime;

import com.prutwi.qwikticket.domain.ShowSeat;
import com.prutwi.qwikticket.domain.ShowSeatStatus;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * Publishes seat-state changes to everyone watching a show.
 *
 * <p>Failures here must never fail a booking: if the broker is down the seat is still
 * correctly locked in the database and the next poll picks it up. So every publish is
 * best-effort and logged, never propagated.
 */
@Component
public class SeatEventPublisher {

    private static final Logger log = LoggerFactory.getLogger(SeatEventPublisher.class);

    private final SimpMessagingTemplate messagingTemplate;

    public SeatEventPublisher(SimpMessagingTemplate messagingTemplate) {
        this.messagingTemplate = messagingTemplate;
    }

    public void seatsChanged(Long showId, List<ShowSeat> seats, String action) {
        try {
            List<Map<String, Object>> payload = seats.stream()
                    .map(ss -> Map.<String, Object>of(
                            "showSeatId", ss.getId(),
                            "seatId", ss.getSeat().getId(),
                            "label", ss.getSeat().label(),
                            "status", ss.getStatus().name(),
                            "price", ss.getPrice()))
                    .toList();

            messagingTemplate.convertAndSend(
                    "/topic/shows/" + showId + "/seats",
                    Map.of(
                            "type", "SEAT_UPDATE",
                            "action", action,
                            "showId", showId,
                            "seats", payload,
                            "at", Instant.now().toString()));
        } catch (Exception ex) {
            log.warn("Could not publish seat update for show {}: {}", showId, ex.getMessage());
        }
    }

    public void seatsChanged(Long showId, List<ShowSeat> seats) {
        seatsChanged(showId, seats, "UPDATE");
    }

    public void countChanged(Long showId, long available) {
        try {
            messagingTemplate.convertAndSend(
                    "/topic/shows/" + showId + "/seats",
                    Map.of(
                            "type", "AVAILABILITY_COUNT",
                            "showId", showId,
                            "available", available,
                            "at", Instant.now().toString()));
        } catch (Exception ex) {
            log.warn("Could not publish availability count for show {}: {}", showId, ex.getMessage());
        }
    }

    public void send(Long showId, ShowSeatStatus status, String action) {
        // overload kept intentionally tiny for one-off notifications
        messagingTemplate.convertAndSend("/topic/shows/" + showId + "/seats",
                Map.of("type", action, "status", status.name()));
    }
}
