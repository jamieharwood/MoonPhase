package org.iHarwood;

import org.iHarwood.calculation.CalculationOrchestrator;
import org.junit.jupiter.api.Test;
import org.springframework.boot.DefaultApplicationArguments;

import java.util.List;
import java.util.Optional;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Only the cron run writes history; start-up and manual refreshes update the live view only. */
class MainHistoryTest {

    private final CalculationOrchestrator orchestrator = mock(CalculationOrchestrator.class);
    private final AstronomicalDataService data = mock(AstronomicalDataService.class);
    private final AstronomicalSnapshot snapshot = mock(AstronomicalSnapshot.class);
    private final Main main = new Main(orchestrator, Optional.of(data));

    MainHistoryTest() {
        when(orchestrator.computeCurrentResult())
                .thenReturn(new CalculationOrchestrator.LiveComputeResult(snapshot, List.of()));
    }

    @Test
    void theCronRunRecordsHistory() {
        main.scheduledUpdate();
        verify(data).publishSnapshot(snapshot, true);
        verify(orchestrator).deliverSideEffects(any());
    }

    @Test
    void startUpDoesNotRecordHistory() {
        main.run(new DefaultApplicationArguments());
        verify(data).publishSnapshot(snapshot, false);
        verify(data, never()).publishSnapshot(snapshot, true);
    }

    @Test
    void aManualRefreshDoesNotRecordHistory() {
        main.update();
        main.update();
        verify(data, times(2)).publishSnapshot(snapshot, false);
        verify(data, never()).publishSnapshot(snapshot, true);
    }

    @Test
    void onlyARecordedPublishReachesHistory() {
        HistoryService history = mock(HistoryService.class);
        AstronomicalDataService service = new AstronomicalDataService(tools.jackson.databind.json.JsonMapper.shared(),
                Optional.of(history));
        service.publishSnapshot(snapshot, false);
        verify(history, never()).save(any());
        service.publishSnapshot(snapshot, true);
        verify(history).save(snapshot);
    }

    @Test
    void theCronRunsOnceADayAtMidnightUtc() throws Exception {
        java.lang.reflect.Method cronMethod = Main.class.getMethod("scheduledUpdate");
        org.springframework.scheduling.annotation.Scheduled scheduled =
                cronMethod.getAnnotation(org.springframework.scheduling.annotation.Scheduled.class);
        org.junit.jupiter.api.Assertions.assertEquals("UTC", scheduled.zone());
        String cron = new org.iHarwood.config.AppProperties().getCron();
        java.util.Properties props = new java.util.Properties();
        try (var in = getClass().getResourceAsStream("/application.properties")) {
            props.load(in);
        }
        org.junit.jupiter.api.Assertions.assertEquals("${CRON_SCHEDULE:" + cron + "}", props.getProperty("app.cron"));
        var expression = org.springframework.scheduling.support.CronExpression.parse(cron);
        var from = java.time.ZonedDateTime.parse("2026-12-04T07:35:00Z").withZoneSameInstant(java.time.ZoneOffset.UTC);
        var next = expression.next(from);
        org.junit.jupiter.api.Assertions.assertEquals(java.time.ZonedDateTime.parse("2026-12-05T00:00:00Z"), next);
        org.junit.jupiter.api.Assertions.assertEquals(java.time.ZonedDateTime.parse("2026-12-06T00:00:00Z"), expression.next(next));
    }
}
