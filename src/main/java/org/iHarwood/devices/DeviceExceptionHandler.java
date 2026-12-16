package org.iHarwood.devices;

import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.LinkedHashMap;
import java.util.Map;

/** Device API errors are a stable {@code error} code and, for a limit, {@code Retry-After}. */
@RestControllerAdvice
@ConditionalOnWebApplication
public class DeviceExceptionHandler {

    @ExceptionHandler(DeviceException.class)
    public ResponseEntity<Map<String, Object>> handle(DeviceException exception) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("error", exception.getMessage());
        ResponseEntity.BodyBuilder response = ResponseEntity.status(exception.status()).cacheControl(CacheControl.noStore());
        if (exception.retryAfterSeconds() != null) {
            response.header("Retry-After", Long.toString(exception.retryAfterSeconds()));
        }
        return response.body(body);
    }
}
