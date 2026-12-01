package com.prutwi.qwikticket.common;

public final class BadRequestException extends AppException {
    public BadRequestException(String message) {
        super(400, message);
    }
}
