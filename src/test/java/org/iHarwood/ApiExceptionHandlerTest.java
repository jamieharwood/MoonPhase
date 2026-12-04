package org.iHarwood;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.ConstraintViolationException;
import jakarta.validation.Validation;
import jakarta.validation.executable.ExecutableValidator;
import org.junit.jupiter.api.Test;
import org.springframework.http.ResponseEntity;

import java.lang.reflect.Method;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ExecutorService;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;

class ApiExceptionHandlerTest {

    @Test
    void constraintViolationsBecome400WithoutAStackTrace() throws Exception {
        DashboardController controller = new DashboardController(mock(AstronomicalDataService.class),
                Optional.empty(), mock(Main.class), mock(ExecutorService.class));
        ExecutableValidator validator = Validation.buildDefaultValidatorFactory().getValidator().forExecutables();
        Method method = DashboardController.class.getMethod("history", String.class, int.class);
        Set<ConstraintViolation<DashboardController>> violations =
                validator.validateParameters(controller, method, new Object[]{"daylightHours", 0});
        assertFalse(violations.isEmpty());

        ResponseEntity<Map<String, Object>> response =
                new ApiExceptionHandler().invalidParameters(new ConstraintViolationException(violations));

        assertEquals(400, response.getStatusCode().value());
        assertEquals("invalid request", response.getBody().get("error"));
        String details = response.getBody().get("details").toString();
        assertTrue(details.contains("limit"), details);
        assertFalse(details.contains("Exception"));
    }
}
