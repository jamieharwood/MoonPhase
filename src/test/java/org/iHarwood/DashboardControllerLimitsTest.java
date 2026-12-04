package org.iHarwood;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.executable.ExecutableValidator;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.validation.annotation.Validated;

import java.lang.reflect.Method;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ExecutorService;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Bean Validation and the handler backstop for history limit and populate days. */
class DashboardControllerLimitsTest {

    private HistoryService history;
    private DashboardController controller;
    private ExecutableValidator validator;

    @BeforeEach
    void setUp() {
        history = mock(HistoryService.class);
        when(history.getHistory(anyString(), anyInt())).thenReturn(List.of());
        when(history.exportCsv(anyString(), anyInt())).thenReturn("timestamp,value\n");
        controller = new DashboardController(mock(AstronomicalDataService.class), Optional.of(history),
                mock(Main.class), mock(ExecutorService.class));
        Validator factory = Validation.buildDefaultValidatorFactory().getValidator();
        validator = factory.forExecutables();
    }

    @Test
    void parameterDefaultsStayTiedToTheConstants() {
        assertEquals(ApiLimits.HISTORY_DEFAULT_POINTS, Integer.parseInt(ApiLimits.HISTORY_DEFAULT_POINTS_PARAM));
        assertEquals(ApiLimits.EXPORT_DEFAULT_POINTS, Integer.parseInt(ApiLimits.EXPORT_DEFAULT_POINTS_PARAM));
        assertEquals(ApiLimits.POPULATE_DEFAULT_DAYS, Long.parseLong(ApiLimits.POPULATE_DEFAULT_DAYS_PARAM));
        assertEquals(ApiLimits.HISTORY_MAX_POINTS, ApiLimits.EXPORT_DEFAULT_POINTS);
        assertNotNull(DashboardController.class.getAnnotation(Validated.class));
    }

    @Test
    void historyAndExportRejectLimitsOutsideOneToMax() {
        assertEquals(400, controller.history("daylightHours", 0).getStatusCode().value());
        assertEquals(400, controller.history("daylightHours", -1).getStatusCode().value());
        assertEquals(400, controller.history("daylightHours", ApiLimits.HISTORY_MAX_POINTS + 1).getStatusCode().value());
        assertEquals(200, controller.history("daylightHours", 1).getStatusCode().value());
        assertEquals(200, controller.history("daylightHours", ApiLimits.HISTORY_MAX_POINTS).getStatusCode().value());
        assertEquals(400, controller.history("notAMetric", 60).getStatusCode().value());

        DashboardController historyOff = new DashboardController(mock(AstronomicalDataService.class), Optional.empty(),
                mock(Main.class), mock(ExecutorService.class));
        assertEquals(400, historyOff.history("daylightHours", 0).getStatusCode().value());
        assertEquals(503, historyOff.history("daylightHours", 60).getStatusCode().value());
        assertEquals(400, historyOff.exportHistory("daylightHours", ApiLimits.HISTORY_MAX_POINTS + 1).getStatusCode().value());

        assertEquals(400, controller.exportHistory("daylightHours", 0).getStatusCode().value());
        assertEquals(400, controller.exportHistory("daylightHours", ApiLimits.HISTORY_MAX_POINTS + 1).getStatusCode().value());
        assertEquals(200, controller.exportHistory("daylightHours", ApiLimits.EXPORT_DEFAULT_POINTS).getStatusCode().value());
    }

    @Test
    void beanValidationMatchesTheHandlerBounds() throws Exception {
        assertTrue(violations("populateHistory", new Class<?>[]{long.class},
                new Object[]{0L}).size() > 0);
        assertTrue(violations("populateHistory", new Class<?>[]{long.class},
                new Object[]{ApiLimits.POPULATE_MAX_DAYS + 1}).size() > 0);
        assertTrue(violations("populateHistory", new Class<?>[]{long.class},
                new Object[]{1L}).isEmpty());
        assertTrue(violations("populateHistory", new Class<?>[]{long.class},
                new Object[]{ApiLimits.POPULATE_MAX_DAYS}).isEmpty());

        assertTrue(violations("history", new Class<?>[]{String.class, int.class},
                new Object[]{"daylightHours", 0}).size() > 0);
        assertTrue(violations("history", new Class<?>[]{String.class, int.class},
                new Object[]{"daylightHours", ApiLimits.HISTORY_MAX_POINTS + 1}).size() > 0);
        assertTrue(violations("history", new Class<?>[]{String.class, int.class},
                new Object[]{"daylightHours", ApiLimits.HISTORY_MAX_POINTS}).isEmpty());

        assertTrue(violations("exportHistory", new Class<?>[]{String.class, int.class},
                new Object[]{"daylightHours", 0}).size() > 0);
        assertTrue(violations("exportHistory", new Class<?>[]{String.class, int.class},
                new Object[]{"daylightHours", ApiLimits.EXPORT_DEFAULT_POINTS}).isEmpty());
    }

    private Set<ConstraintViolation<DashboardController>> violations(String name, Class<?>[] types, Object[] args)
            throws Exception {
        Method method = DashboardController.class.getMethod(name, types);
        return validator.validateParameters(controller, method, args);
    }

    @Test
    void skyEventsCanStartFromAnEarlierDay() {
        // From two days after the Geminids' peak, the list starts with that peak, not next year's.
        List<java.util.Map<String, Object>> events = controller.skyEvents(40, java.time.LocalDate.of(2026, 12, 12));
        assertEquals("2026-12-14", events.stream().filter(e -> "geminids".equals(e.get("key")))
                .findFirst().orElseThrow().get("date"));
        // Out-of-range dates are clamped rather than refused.
        assertFalse(controller.skyEvents(5, java.time.LocalDate.of(1, 1, 1)).isEmpty());
        assertEquals(8, controller.skyEvents(8, null).size());
    }
}
