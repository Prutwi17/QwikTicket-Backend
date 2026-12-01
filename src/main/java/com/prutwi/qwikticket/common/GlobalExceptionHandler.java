package com.prutwi.qwikticket.common;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Instant;
import java.util.HashMap;
import java.util.Map;

/**
 * Turns every failure into one stable JSON shape so the frontend never has to guess:
 * {@code { timestamp, status, error, message, fieldErrors? }}.
 */
@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @ExceptionHandler(AppException.class)
    public ResponseEntity<Map<String, Object>> handleApp(AppException ex) {
        return body(ex.getStatus(), ex.getMessage(), null);
    }

    /**
     * The single most important handler in the application: the unique-constraint
     * violation on {@code booking_items.show_seat_id} is what a losing concurrent
     * booker sees, so it must surface as a clear 409 rather than a 500.
     */
    @ExceptionHandler(org.springframework.dao.DataIntegrityViolationException.class)
    public ResponseEntity<Map<String, Object>> handleIntegrity(
            org.springframework.dao.DataIntegrityViolationException ex) {
        String detail = String.valueOf(ex.getMostSpecificCause().getMessage());
        if (detail.contains("uq_seat_reservation")) {
            return body(409, "One of those seats was just booked by another user. Please pick again.", null);
        }
        if (detail.contains("uq_seat_lock_target")) {
            return body(409, "One of those seats was just locked by another user. Please pick again.", null);
        }
        if (detail.contains("uq_show_seat")) {
            return body(409, "That seat already exists for this show.", null);
        }
        return body(409, "The request conflicts with existing data.", null);
    }

    @ExceptionHandler(org.springframework.orm.ObjectOptimisticLockingFailureException.class)
    public ResponseEntity<Map<String, Object>> handleOptimistic(
            org.springframework.orm.ObjectOptimisticLockingFailureException ex) {
        return body(409, "That seat changed while you were booking. Please refresh and try again.", null);
    }

    @ExceptionHandler(org.springframework.dao.ConcurrencyFailureException.class)
    public ResponseEntity<Map<String, Object>> handleConcurrency(
            org.springframework.dao.ConcurrencyFailureException ex) {
        return body(409, "High contention on those seats. Please try again.", null);
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<Map<String, Object>> handleValidation(MethodArgumentNotValidException ex) {
        Map<String, String> fieldErrors = new HashMap<>();
        for (FieldError fe : ex.getBindingResult().getFieldErrors()) {
            fieldErrors.put(fe.getField(), fe.getDefaultMessage());
        }
        String message = fieldErrors.isEmpty() ? "Validation failed" : fieldErrors.values().iterator().next();
        return body(400, message, fieldErrors);
    }

    @ExceptionHandler(org.springframework.security.access.AccessDeniedException.class)
    public ResponseEntity<Map<String, Object>> handleAccessDenied(
            org.springframework.security.access.AccessDeniedException ex) {
        return body(403, "You do not have permission to perform this action.", null);
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<Map<String, Object>> handleIllegalArgument(IllegalArgumentException ex) {
        return body(400, ex.getMessage(), null);
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<Map<String, Object>> handleGeneric(Exception ex) {
        // Never let an unexpected failure vanish: the client gets a safe message, the
        // log gets the whole trace.
        log.error("Unhandled exception while serving a request", ex);
        return body(500, "Something went wrong on our side. Please try again.", null);
    }

    private ResponseEntity<Map<String, Object>> body(int status, String message, Map<String, String> fieldErrors) {
        Map<String, Object> payload = new HashMap<>();
        payload.put("timestamp", Instant.now().toString());
        payload.put("status", status);
        payload.put("error", HttpStatus.valueOf(status).getReasonPhrase());
        payload.put("message", message);
        if (fieldErrors != null && !fieldErrors.isEmpty()) {
            payload.put("fieldErrors", fieldErrors);
        }
        return ResponseEntity.status(status).body(payload);
    }
}
