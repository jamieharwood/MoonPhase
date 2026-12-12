package org.iHarwood.feeds;

import org.iHarwood.config.AppProperties;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CometsFeedTest {

    @Test
    void cobsFixtureKeepsActiveCometsAtOrBrighterThanTheCutoff() throws Exception {
        CometsReport.Page page = CometsFeed.parse(fixture("cobs-comets.json"), 10.0);

        assertEquals(List.of(
                "C/2026 F1 (Third)",
                "C/2025 B2 (Bright)",
                "C/2026 E1 (Sixth)",
                "P/2023 C3 (Mid)",
                "C/2024 A1 (Ninth)"),
                page.comets().stream().map(CometsReport.Comet::fullname).toList());

        CometsReport.Comet brightest = page.comets().get(0);
        assertEquals(4.2, brightest.currentMag(), 1e-9);
        assertEquals(3.1, brightest.peakMag(), 1e-9);
        assertEquals("2026-08-01", brightest.peakMagDate());
        assertEquals("2026-08-02", brightest.perihelionDate());

        CometsReport.Comet mid = page.comets().get(3);
        assertEquals(7.25, mid.currentMag(), 1e-9);
        assertNull(mid.peakMag());
        assertNull(mid.peakMagDate());
        assertEquals("2026-06-01 00:00", mid.perihelionDate());

        CometsReport.Comet ninth = page.comets().get(4);
        assertEquals(9.4, ninth.currentMag(), 1e-9);
        assertEquals(6.1, ninth.peakMag(), 1e-9);
        assertEquals("2026-03-01", ninth.peakMagDate());
        assertEquals("2026-02-20 12:00", ninth.perihelionDate());
        assertTrue(page.comets().stream().noneMatch(comet -> comet.fullname().contains("Dim")
                || comet.fullname().contains("Inactive")
                || comet.fullname().contains("Blank")
                || comet.fullname().contains("Null")
                || comet.fullname().contains("Unreadable")
                || comet.fullname().contains("Over")
                || comet.fullname().contains("Edge")));
    }

    @Test
    void theMagnitudeCutoffAndAnEmptyArchiveBothReturnNothingUseful() throws Exception {
        assertTrue(CometsFeed.parse(fixture("cobs-comets.json"), 1.0).comets().isEmpty());
        assertEquals(1, CometsFeed.parse(
                "{\"objects\":[{\"fullname\":\"Edge\",\"current_mag\":\"10.0\",\"is_active\":true}]}", 10.0)
                .comets().size());
        assertTrue(CometsFeed.parse(
                "{\"objects\":[{\"fullname\":\"Over\",\"current_mag\":\"10.1\",\"is_active\":true}]}", 10.0)
                .comets().isEmpty());
        CometsReport.Page edge = CometsFeed.parse(fixture("cobs-comets.json"), 4.2);
        assertEquals(List.of("C/2026 F1 (Third)"),
                edge.comets().stream().map(CometsReport.Comet::fullname).toList());
        assertTrue(CometsFeed.parse("{\"objects\":[]}", 10.0).comets().isEmpty());
        assertThrows(IllegalStateException.class, () -> CometsFeed.parse("{\"info\":{}}", 10.0));
        assertThrows(IllegalStateException.class, () -> CometsFeed.parse("not json", 10.0));

        AppProperties.Feeds feeds = new AppProperties().getFeeds();
        assertEquals(10.0, feeds.getComets().getMaxMag(), 0.0);
        assertEquals(Duration.ofHours(6), feeds.getCometsTtl());
        assertEquals(Duration.ofHours(48), feeds.getCometsStale());
        assertEquals("https://cobs.si/api/comet_list.api", CometsFeed.COMETS.toString());
    }

    private static String fixture(String name) throws IOException {
        try (InputStream in = CometsFeedTest.class.getResourceAsStream("/feeds/" + name)) {
            if (in == null) {
                throw new IOException("missing fixture " + name);
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
