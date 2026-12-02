package org.iHarwood;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.ConstraintViolationException;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Method validation ({@code @Min}/{@code @Max} on controller parameters) throws
 * {@link ConstraintViolationException} from Spring's {@code MethodValidationInterceptor}.
 * Map that to a 400 with the field messages and no stack trace.
 */
@RestControllerAdvice
@ConditionalOnWebApplication
public class ApiExceptionHandler {

    @ExceptionHandler(ConstraintViolationException.class)
    public ResponseEntity<Map<String, Object>> invalidParameters(ConstraintViolationException exception) {
        List<String> details = exception.getConstraintViolations().stream()
                .map(ApiExceptionHandler::detail)
                .toList();
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("error", "invalid request");
        body.put("details", details);
        return ResponseEntity.badRequest().body(body);
    }

    private static String detail(ConstraintViolation<?> violation) {
        String path = violation.getPropertyPath().toString();
        int dot = path.lastIndexOf('.');
        String field = dot >= 0 ? path.substring(dot + 1) : path;
        return field + ": " + violation.getMessage();
    }
}
