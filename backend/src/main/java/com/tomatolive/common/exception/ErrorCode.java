package com.tomatolive.common.exception;

import org.springframework.http.HttpStatus;

public enum ErrorCode {
    BAD_REQUEST(HttpStatus.BAD_REQUEST),
    VALIDATION_ERROR(HttpStatus.BAD_REQUEST),
    MISSING_IDEMPOTENCY_KEY(HttpStatus.BAD_REQUEST),
    AMOUNT_MISMATCH(HttpStatus.BAD_REQUEST),
    INVALID_COORDINATES(HttpStatus.BAD_REQUEST),

    UNAUTHORIZED(HttpStatus.UNAUTHORIZED),
    INVALID_CREDENTIALS(HttpStatus.UNAUTHORIZED),
    INVALID_WEBHOOK_SIGNATURE(HttpStatus.UNAUTHORIZED),

    FORBIDDEN(HttpStatus.FORBIDDEN),
    OFFER_OWNERSHIP_MISMATCH(HttpStatus.FORBIDDEN),

    NOT_FOUND(HttpStatus.NOT_FOUND),
    ORDER_NOT_FOUND(HttpStatus.NOT_FOUND),
    RIDER_NOT_FOUND(HttpStatus.NOT_FOUND),
    RESTAURANT_NOT_FOUND(HttpStatus.NOT_FOUND),
    OFFER_NOT_FOUND(HttpStatus.NOT_FOUND),

    CONFLICT(HttpStatus.CONFLICT),
    EMAIL_ALREADY_EXISTS(HttpStatus.CONFLICT),
    INVALID_STATE_TRANSITION(HttpStatus.CONFLICT),
    PAYMENT_REQUIRED(HttpStatus.CONFLICT),
    IDEMPOTENCY_KEY_CONFLICT(HttpStatus.CONFLICT),
    DUPLICATE_WEBHOOK_EVENT(HttpStatus.CONFLICT),
    OFFER_EXPIRED(HttpStatus.CONFLICT),
    OFFER_ALREADY_PROCESSED(HttpStatus.CONFLICT),
    ORDER_ALREADY_ASSIGNED(HttpStatus.CONFLICT),
    RIDER_CAPACITY_EXCEEDED(HttpStatus.CONFLICT),

    RATE_LIMIT_EXCEEDED(HttpStatus.TOO_MANY_REQUESTS),
    INTERNAL_ERROR(HttpStatus.INTERNAL_SERVER_ERROR);

    private final HttpStatus status;

    ErrorCode(HttpStatus status) {
        this.status = status;
    }

    public HttpStatus getStatus() {
        return status;
    }
}
