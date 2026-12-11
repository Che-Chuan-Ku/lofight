package net.daywar.account.web;

import java.time.Duration;

/** Business failure mapped to an {@link ErrorCode}; optional Retry-After for 423 / 429. */
public class ApiException extends RuntimeException {

    private final transient ErrorCode errorCode;
    private final transient Duration retryAfter;

    public ApiException(ErrorCode errorCode) {
        this(errorCode, null);
    }

    public ApiException(ErrorCode errorCode, Duration retryAfter) {
        super(errorCode.code(), null, false, false);
        this.errorCode = errorCode;
        this.retryAfter = retryAfter;
    }

    public ErrorCode errorCode() {
        return errorCode;
    }

    public Duration retryAfter() {
        return retryAfter;
    }
}
