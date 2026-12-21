package net.daywar.account.web;

import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.NoHandlerFoundException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

/**
 * Maps every failure onto the envelope. Request bodies and exception messages are never logged: they can carry
 * passwords, tokens or email addresses. Unexpected exceptions are logged with their stack frames (RedactedErrorLog).
 */
@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @ExceptionHandler(ApiException.class)
    public ResponseEntity<ApiResponse<Map<String, Object>>> handleApi(ApiException ex) {
        ResponseEntity.BodyBuilder builder = ResponseEntity.status(ex.errorCode().status()).cacheControl(CacheControl.noStore());
        if (ex.retryAfter() != null) {
            builder.header(HttpHeaders.RETRY_AFTER, Long.toString(Math.max(1, ex.retryAfter().toSeconds())));
        }
        return builder.body(ApiResponse.error(ex.errorCode()));
    }

    @ExceptionHandler({HttpMessageNotReadableException.class, HttpMediaTypeNotSupportedException.class})
    public ResponseEntity<ApiResponse<Map<String, Object>>> handleUnreadable(Exception ex) {
        return toResponse(ErrorCode.INVALID_REQUEST);
    }

    @ExceptionHandler({NoHandlerFoundException.class, NoResourceFoundException.class,
            HttpRequestMethodNotSupportedException.class})
    public ResponseEntity<ApiResponse<Map<String, Object>>> handleNotFound(Exception ex) {
        return toResponse(ErrorCode.NOT_FOUND);
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiResponse<Map<String, Object>>> handleUnknown(Exception ex) {
        // Stack trace with class names and frames, but every exception message replaced by a fixed text: messages of
        // driver / framework exceptions may echo request values.
        RedactedErrorLog.error(log, ex, "unhandled_exception type={}", ex.getClass().getName());
        return toResponse(ErrorCode.INTERNAL);
    }

    private static ResponseEntity<ApiResponse<Map<String, Object>>> toResponse(ErrorCode code) {
        return ResponseEntity.status(code.status()).cacheControl(CacheControl.noStore()).body(ApiResponse.error(code));
    }
}
