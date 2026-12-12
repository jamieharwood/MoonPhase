package org.iHarwood.feeds;

import org.iHarwood.config.AppProperties;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AsteroidsFeedTest {

    private static final Instant NOW = Instant.parse("2026-12-12T12:00:00Z");

    @Test
    void cadFixtureParsesEnglishDatesDistancesSizesAndDropsThePast() throws Exception {
        Locale previous = Locale.getDefault();
        Locale.setDefault(Locale.GERMAN);
        try {
            AsteroidsReport.Page all = AsteroidsFeed.parse(fixture("cad-approaches.json"));
            assertEquals(6, all.approaches().size());
            assertTrue(all.approaches().stream().noneMatch(item -> item.name().contains("skip")));

            AsteroidsReport.Page upcoming = all.upcoming(NOW, 20);
            assertEquals(5, upcoming.approaches().size());
            assertEquals("(2026 CD)", upcoming.approaches().get(0).name());
            assertEquals("(2026 AB)", upcoming.approaches().get(1).name());
            assertEquals("(2026 GH)", upcoming.approaches().get(2).name());
            assertEquals("(2026 EF)", upcoming.approaches().get(3).name());
            assertEquals("(2026 IJ)", upcoming.approaches().get(4).name());
            assertTrue(upcoming.approaches().stream().noneMatch(item -> "(2010 VQ)".equals(item.name())));

            AsteroidsReport.Approach close = find(upcoming, "(2026 AB)");
            assertEquals("2026-12-22T04:54:00Z", close.time());
            assertFalse(close.timeUncertain());
            assertEquals(0.0020 / AsteroidsFeed.AU_PER_LUNAR_DISTANCE, close.distanceLd(), 1e-12);
            assertTrue(close.distanceLd() <= 1.0);
            assertEquals(8.25, close.speedKmS(), 1e-9);
            double factor = Math.pow(10, -22.0 / 5.0);
            assertEquals(1329.0 / Math.sqrt(0.25) * factor, close.sizeMinKm(), 1e-9);
            assertEquals(1329.0 / Math.sqrt(0.05) * factor, close.sizeMaxKm(), 1e-9);
            assertTrue(close.sizeMinKm() < close.sizeMaxKm());

            AsteroidsReport.Approach measured = find(upcoming, "(2026 CD)");
            assertEquals("2026-12-18T06:29:00Z", measured.time());
            assertTrue(measured.timeUncertain());
            assertEquals(0.0117 / 0.0025696, measured.distanceLd(), 1e-12);
            assertEquals(0.420, measured.sizeMinKm(), 1e-12);
            assertEquals(0.420, measured.sizeMaxKm(), 1e-12);
            assertEquals(14.2, measured.speedKmS(), 1e-9);

            AsteroidsReport.Approach hour = find(upcoming, "(2026 GH)");
            assertTrue(hour.timeUncertain());
            assertTrue(hour.sizeMinKm() < hour.sizeMaxKm());

            AsteroidsReport.Approach noSize = find(upcoming, "(2026 EF)");
            assertFalse(noSize.timeUncertain());
            assertNull(noSize.sizeMinKm());
            assertNull(noSize.sizeMaxKm());

            AsteroidsReport.Approach bounded = find(upcoming, "(2026 IJ)");
            assertFalse(bounded.timeUncertain());

            assertEquals(2, all.upcoming(NOW, 2).approaches().size());
            assertEquals(1, all.upcoming(NOW, 1).approaches().size());
            assertEquals(0, all.upcoming(NOW, 0).approaches().size());
            assertTrue(all.upcoming(Instant.parse("2099-01-01T00:00:00Z"), 8).approaches().isEmpty());
        } finally {
            Locale.setDefault(previous);
        }
    }

    @Test
    void timeUncertaintyFlagsOnlyDurationsLongerThanOneHour() {
        assertFalse(AsteroidsFeed.timeUncertain("< 00:01"));
        assertFalse(AsteroidsFeed.timeUncertain("00:45"));
        assertFalse(AsteroidsFeed.timeUncertain("01:00"));
        assertFalse(AsteroidsFeed.timeUncertain("< 01:00"));
        assertTrue(AsteroidsFeed.timeUncertain("01:01"));
        assertTrue(AsteroidsFeed.timeUncertain("1_08:56"));
        assertTrue(AsteroidsFeed.timeUncertain("5_15:51"));
        assertFalse(AsteroidsFeed.timeUncertain(null));
        assertFalse(AsteroidsFeed.timeUncertain("   "));
        assertFalse(AsteroidsFeed.timeUncertain("soon"));
    }

    @Test
    void englishMonthNamesDoNotDependOnTheDefaultLocaleFormatter() {
        Locale previous = Locale.getDefault();
        Locale.setDefault(Locale.FRENCH);
        try {
            DateTimeFormatter local = DateTimeFormatter.ofPattern("uuuu-MMM-dd HH:mm");
            assertThrows(Exception.class, () -> LocalDateTime.parse("2026-Dec-22 04:54", local));
            assertEquals(Instant.parse("2026-12-22T04:54:00Z"),
                    AsteroidsFeed.parseCadTime("2026-Dec-22 04:54"));
            assertEquals(LocalDateTime.parse("2026-Dec-22 04:54:07",
                            DateTimeFormatter.ofPattern("uuuu-MMM-dd HH:mm:ss", Locale.ENGLISH))
                    .toInstant(ZoneOffset.UTC),
                    AsteroidsFeed.parseCadTime("2026-Dec-22 04:54:07"));
        } finally {
            Locale.setDefault(previous);
        }
    }

    @Test
    void aPayloadWithoutDataIsRejectedAndTheWindowMatchesTheDefaults() {
        assertThrows(IllegalStateException.class, () -> AsteroidsFeed.parse("{\"code\":\"400\"}"));
        assertThrows(IllegalStateException.class, () -> AsteroidsFeed.parse("not json"));
        AppProperties.Feeds feeds = new AppProperties().getFeeds();
        assertEquals(Duration.ofHours(12), feeds.getAsteroidsTtl());
        assertEquals(Duration.ofHours(48), feeds.getAsteroidsStale());
        assertTrue(AsteroidsFeed.CAD.toString().contains("date-max=%2B60"));
        assertTrue(AsteroidsFeed.CAD.toString().contains("dist-max=0.05"));
        assertFalse(AsteroidsFeed.CAD.toString().contains("date-max=+"));
    }

    private static AsteroidsReport.Approach find(AsteroidsReport.Page page, String name) {
        return page.approaches().stream().filter(item -> name.equals(item.name())).findFirst().orElseThrow();
    }

    private static String fixture(String name) throws IOException {
        try (InputStream in = AsteroidsFeedTest.class.getResourceAsStream("/feeds/" + name)) {
            if (in == null) {
                throw new IOException("missing fixture " + name);
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
