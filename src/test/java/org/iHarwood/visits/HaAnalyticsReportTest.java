package org.iHarwood.visits;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class HaAnalyticsReportTest {

    @Test
    void theOrbitlyEntryIsReadAndOtherIntegrationsAreIgnored() {
        String body = """
                {"hacs":{"total":100,"versions":{"2.0.0":100}},
                 "orbitly":{"total":7,"versions":{"1.4.2":5,"1.4.1+local1":2}}}
                """;
        HaAnalyticsReport report = HaAnalyticsReport.parse(body);
        assertEquals(7, report.active());
        assertEquals(Map.of("1.4.2", 5, "1.4.1+local1", 2), report.versions());
    }

    @Test
    void aMissingOrbitlyEntryIsZeroInstalls() {
        HaAnalyticsReport report = HaAnalyticsReport.parse("{\"hacs\":{\"total\":3,\"versions\":{\"1.0.0\":3}}}");
        assertEquals(0, report.active());
        assertTrue(report.versions().isEmpty());
        assertEquals(0, HaAnalyticsReport.parse("{}").active());
    }

    @Test
    void aMissingTotalIsZeroAndUnsafeVersionKeysAreDropped() {
        String body = """
                {"orbitly":{"versions":{"1.0.0":3,"bad version":1,"<script>":9,"1.2.0":"nope","":4}}}
                """;
        HaAnalyticsReport report = HaAnalyticsReport.parse(body);
        assertEquals(0, report.active());
        assertEquals(Map.of("1.0.0", 3), report.versions());
    }

    @Test
    void malformedJsonAndANonObjectEntryAreRejected() {
        assertThrows(RuntimeException.class, () -> HaAnalyticsReport.parse("not-json"));
        assertThrows(RuntimeException.class, () -> HaAnalyticsReport.parse("[]"));
        assertThrows(RuntimeException.class, () -> HaAnalyticsReport.parse("{\"orbitly\":4}"));
        assertThrows(RuntimeException.class, () -> HaAnalyticsReport.parse(null));
    }
}
