package com.prutwi.qwikticket.controller;

import com.prutwi.qwikticket.domain.SeatLock;
import com.prutwi.qwikticket.dto.ShowDtos.LockRequest;
import com.prutwi.qwikticket.dto.ShowDtos.LockResponse;
import com.prutwi.qwikticket.dto.ShowDtos.SeatMapSeat;
import com.prutwi.qwikticket.security.CurrentUser;
import com.prutwi.qwikticket.service.SeatLockService;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * Temporary seat holding.
 *
 * <p>Deliberately open to anonymous visitors: forcing a sign-in before a customer can even
 * hold a seat is a common way to lose them. Identity is attached when we have one, and the
 * booking step (which does require auth) re-validates the hold anyway.
 */
@RestController
@RequestMapping("/api/locks")
public class LockController {

    private final SeatLockService seatLockService;

    public LockController(SeatLockService seatLockService) {
        this.seatLockService = seatLockService;
    }

    /** Holds seats for {@code lockTtlSeconds}. Reusing a token renews the countdown. */
    @PostMapping
    public LockResponse lock(@Valid @RequestBody LockRequest request) {
        var principal = CurrentUser.orNull();
        Long userId = principal == null ? null : principal.id();

        SeatLockService.AcquireResult result = seatLockService.acquire(
                request.showId(), request.seatIds(), request.lockToken(), userId);

        List<SeatMapSeat> seats = result.accepted().stream()
                .map(ss -> new SeatMapSeat(
                        ss.getId(),
                        ss.getSeat().getId(),
                        ss.getSeat().label(),
                        ss.getSeat().getRowLabel(),
                        ss.getSeat().getSeatNumber(),
                        ss.getSeat().getSeatType().name(),
                        ss.getPrice(),
                        ss.getStatus().name(),
                        (int) result.secondsRemaining()))
                .toList();

        return new LockResponse(
                result.lockToken(),
                result.expiresAt().toString(),
                result.secondsRemaining(),
                seats,
                result.rejected());
    }

    /** Gives a hold back — the "clear selection" / navigating away path. */
    @DeleteMapping("/{token}")
    public ResponseEntity<Map<String, Object>> unlock(@PathVariable String token) {
        int released = seatLockService.releaseByToken(token);
        return ResponseEntity.ok(Map.of("released", released));
    }

    /** Inspects a hold; used by the client to restore its countdown after a refresh. */
    @GetMapping("/{token}")
    public Map<String, Object> status(@PathVariable String token) {
        SeatLock lock = seatLockService.findByToken(token);
        return Map.of(
                "lockToken", lock.getLockToken(),
                "showId", lock.getShowId(),
                "expiresAt", lock.getExpiresAt().toString(),
                "secondsRemaining", lock.secondsRemaining(Instant.now()));
    }
}
