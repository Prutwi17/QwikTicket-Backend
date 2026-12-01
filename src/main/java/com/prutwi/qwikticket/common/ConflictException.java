package com.prutwi.qwikticket.common;

/**
 * 409 — the request was well-formed but the world moved underneath it, most notably
 * "someone else just took one of these seats".
 */
public final class ConflictException extends AppException {
    public ConflictException(String message) {
        super(409, message);
    }
}
