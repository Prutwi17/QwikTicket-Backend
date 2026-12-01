package com.prutwi.qwikticket.common;

public final class ForbiddenException extends AppException {
    public ForbiddenException(String message) {
        super(403, message);
    }
}
