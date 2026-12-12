package org.iHarwood.feeds;

import org.iHarwood.config.AppProperties;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CometsFeedTest {

    @Test
    void cobsFixtureKeepsFutureApparitionsInChronologicalOrder() throws Exception {
        LocalDate today = LocalDate.of(2026, 1, 2);
        CometsReport.Page page = CometsFeed.parse(fixture("cobs-comets.json"), "", 10.0, today);

        assertEquals(List.of(
                "C/2024 A1 (Ninth)",
                "C/2025 B2 (Bright)",
                "A/2022 D4 (Edge)",
                "A/2022 D5 (Over)",
                "P/2023 C3 (Mid)",
                "C/2026 E1 (Sixth)",
                "C/2026 F1 (Third)"),
                page.comets().stream().map(CometsReport.Comet::fullname).toList());

        CometsReport.Comet ninth = page.comets().get(0);
        assertEquals("2026-02-20", ninth.eventDate());
        assertEquals(6.1, ninth.eventMag(), 1e-9);
        assertEquals(9.4, ninth.currentMag(), 1e-9);
        assertEquals("2026-03-01", ninth.peakMagDate());
        assertEquals("2026-02-20 12:00", ninth.perihelionDate());

        CometsReport.Comet mid = page.comets().get(4);
        assertEquals(7.25, mid.currentMag(), 1e-9);
        assertEquals(7.25, mid.eventMag(), 1e-9);
        assertNull(mid.peakMag());
        assertNull(mid.peakMagDate());
        assertEquals("2026-06-01 00:00", mid.perihelionDate());

        CometsReport.Comet third = page.comets().get(6);
        assertEquals(4.2, third.currentMag(), 1e-9);
        assertEquals(3.1, third.eventMag(), 1e-9);
        assertEquals("2026-08-01", third.peakMagDate());
        assertEquals("2026-08-02", third.perihelionDate());
        assertTrue(page.comets().stream().noneMatch(comet -> comet.fullname().contains("Dim")
                || comet.fullname().contains("Inactive")
                || comet.fullname().contains("Blank")
                || comet.fullname().contains("Null")
                || comet.fullname().contains("Unreadable")));
    }

    @Test
    void theMagnitudeCutoffAndAnEmptyArchiveBothReturnNothingUseful() throws Exception {
        LocalDate today = LocalDate.of(2026, 1, 2);
        assertTrue(CometsFeed.parse(fixture("cobs-comets.json"), "", 1.0, today).comets().isEmpty());
        assertEquals(1, CometsFeed.parse(
                "{\"objects\":[{\"fullname\":\"Edge\",\"peak_mag\":\"10.0\",\"peak_mag_date\":\"2026-05-01\",\"is_active\":true}]}",
                "", 10.0, today).comets().size());
        assertTrue(CometsFeed.parse(
                "{\"objects\":[{\"fullname\":\"Over\",\"peak_mag\":\"10.1\",\"peak_mag_date\":\"2026-05-02\",\"is_active\":true}]}",
                "", 10.0, today).comets().isEmpty());
        CometsReport.Page bright = CometsFeed.parse(fixture("cobs-comets.json"), "", 4.0, today);
        assertEquals(List.of("C/2025 B2 (Bright)", "C/2026 F1 (Third)"),
                bright.comets().stream().map(CometsReport.Comet::fullname).toList());
        assertTrue(CometsFeed.parse("{\"objects\":[]}", "", 10.0, today).comets().isEmpty());
        assertThrows(IllegalStateException.class, () -> CometsFeed.parse("{\"info\":{}}", "", 10.0, today));
        assertThrows(IllegalStateException.class, () -> CometsFeed.parse("not json", "", 10.0, today));

        AppProperties.Feeds feeds = new AppProperties().getFeeds();
        assertEquals(10.0, feeds.getComets().getMaxMag(), 0.0);
        assertEquals(Duration.ofHours(6), feeds.getCometsTtl());
        assertEquals(Duration.ofHours(48), feeds.getCometsStale());
        assertEquals("https://cobs.si/api/comet_list.api", CometsFeed.COMETS.toString());
        assertEquals("https://cobs.si/api/elements.api?format=mpc&mag=orb", CometsFeed.ELEMENTS.toString());
    }

    @Test
    void upcomingApparitionsAsOfDecember2026IgnoreStaleCurrentMagnitudes() throws Exception {
        LocalDate today = LocalDate.of(2026, 12, 12);
        CometsReport.Page page = CometsFeed.parse(decemberList(), decemberElements(), 10.0, today);

        assertEquals(List.of(
                "2P/Encke",
                "45P/Honda-Mrkos-Pajdusakova",
                "22P/Kopff",
                "19P/Borrelly",
                "C/1991 L3 (Levy)",
                "1P/Halley"),
                page.comets().stream().map(CometsReport.Comet::fullname).toList());

        CometsReport.Comet encke = page.comets().get(0);
        assertEquals("2027-02-10", encke.eventDate());
        assertEquals(2.99, encke.eventMag(), 0.05);
        assertNull(encke.peakMag());
        assertEquals("2027-02-10 05:27", encke.perihelionDate());

        CometsReport.Comet honda = page.comets().get(1);
        assertEquals("2027-08-31", honda.eventDate());
        assertEquals(9.96, honda.eventMag(), 0.05);
        assertTrue(honda.eventMag() <= 10.0);

        assertEquals(4.0, page.comets().get(2).eventMag(), 0.05);
        assertEquals("2028-06-26", page.comets().get(2).eventDate());
        assertEquals(9.7, page.comets().get(3).eventMag(), 0.05);
        assertEquals("2028-12-11", page.comets().get(3).eventDate());

        assertTrue(page.comets().stream().noneMatch(comet -> comet.fullname().contains("Wilson-Harrington")
                || comet.fullname().contains("SOHO")
                || comet.fullname().contains("Tsuchinshan")
                || comet.fullname().contains("Bok")
                || comet.fullname().contains("Inactive")
                || comet.fullname().contains("P/1991")));

        CometsReport.Page shown = page.upcoming(today, CometsFeed.LIMIT);
        assertEquals(List.of(
                "2P/Encke",
                "45P/Honda-Mrkos-Pajdusakova",
                "22P/Kopff",
                "19P/Borrelly",
                "C/1991 L3 (Levy)"),
                shown.comets().stream().map(CometsReport.Comet::fullname).toList());

        CometsReport.Page afterEncke = page.upcoming(LocalDate.of(2027, 3, 1), CometsFeed.LIMIT);
        assertEquals("45P/Honda-Mrkos-Pajdusakova", afterEncke.comets().get(0).fullname());
        assertTrue(afterEncke.comets().stream().noneMatch(comet -> comet.fullname().equals("2P/Encke")));

        CometsReport.Page afterKopffPerihelion = page.upcoming(LocalDate.of(2028, 6, 27), CometsFeed.LIMIT);
        assertEquals("22P/Kopff", afterKopffPerihelion.comets().get(0).fullname());

        assertTrue(CometsFeed.parse(fixture("cobs-comets.json"), "", 10.0, today).comets().isEmpty());
    }

    /**
     * Real COBS rows from 12 December 2026, trimmed to the comets that decide the card.
     * Magnitudes and dates are the archive's, not invented.
     */
    private static String decemberList() {
        return """
                {"objects":[
                  {"fullname":"107P/Wilson-Harrington","current_mag":"8.8","is_active":true,"peak_mag":"7.2","peak_mag_date":"2022-08-03","perihelion_mag":"7.4","perihelion_date":"2022-08-24 15:45"},
                  {"fullname":"C/2026 A2 (Bok)","current_mag":"12.7","is_active":true,"peak_mag":"12.7","peak_mag_date":"2026-11-25","perihelion_mag":"12.8","perihelion_date":"2026-12-22 08:31"},
                  {"fullname":"342P/SOHO","current_mag":"23.6","is_active":true,"peak_mag":"6.6","peak_mag_date":"2027-02-07","perihelion_mag":"6.6","perihelion_date":"2027-02-07 18:48"},
                  {"fullname":"2P/Encke","current_mag":"13.1","is_active":true,"peak_mag":"-7.6","peak_mag_date":"2027-02-10","perihelion_mag":"-7.6","perihelion_date":"2027-02-10 05:27"},
                  {"fullname":"45P/Honda-Mrkos-Pajdusakova","current_mag":"27.0","is_active":true,"peak_mag":"8.5","peak_mag_date":"2027-08-31","perihelion_mag":"8.5","perihelion_date":"2027-08-31 19:14"},
                  {"fullname":"22P/Kopff","current_mag":"22.5","is_active":true,"peak_mag":"4.0","peak_mag_date":"2028-07-06","perihelion_mag":"4.0","perihelion_date":"2028-06-26 21:55"},
                  {"fullname":"C/2026 C1 (Tsuchinshan)","current_mag":"16.7","is_active":true,"peak_mag":"-0.4","peak_mag_date":"2028-11-10","perihelion_mag":"-0.4","perihelion_date":"2028-11-06 20:07"},
                  {"fullname":"19P/Borrelly","current_mag":"21.5","is_active":true,"peak_mag":"9.7","peak_mag_date":"2028-12-11","perihelion_mag":"9.7","perihelion_date":"2028-12-11 17:30"},
                  {"fullname":"C/1991 L3 (Levy)","current_mag":"31.6","is_active":true,"peak_mag":"9.7","peak_mag_date":"2042-11-07","perihelion_mag":"9.7","perihelion_date":"2042-11-06"},
                  {"fullname":"P/1991 L3 (Levy)","current_mag":"31.6","is_active":true,"peak_mag":"9.7","peak_mag_date":"2042-11-06","perihelion_mag":"9.7","perihelion_date":"2042-11-06"},
                  {"fullname":"1P/Halley","current_mag":"30.0","is_active":true,"peak_mag":null,"peak_mag_date":null,"perihelion_mag":null,"perihelion_date":"2061-07-30 07:10"},
                  {"fullname":"C/2099 Z1 (Inactive)","current_mag":"2.0","is_active":false,"peak_mag":"2.0","peak_mag_date":"2027-06-01","perihelion_mag":"2.0","perihelion_date":"2027-06-01"}
                ]}
                """;
    }

    /** MPC one-line orbits published by COBS for those comets, {@code mag=orb}. */
    private static String decemberElements() {
        return """
                0107P         2022 08 24.6569  0.966700  0.631659   95.4399  266.7783    2.7992  20230225   9.0  4.0  107P/Wilson-Harrington                                   MPC
                CK26A020  2026 12 22.3555  1.937760  0.997667  155.9396  206.5870   82.3066  20261211   2.8 12.1  C/2026 A2 (Bok)                                          MPC
                0342P         2027 02  7.7837  0.051751  0.982974   27.7126   73.2481   11.6725  20261211  20.0  4.0  342P/SOHO                                                MPC
                0002P         2027 02 10.2272  0.338584  0.847331  187.2885  334.0198   11.3479  20261211   9.6 13.9  2P/Encke                                                 MPC
                0045P         2027 08 31.8019  0.558390  0.817338  327.9636   87.6667    4.3236  20261211  13.5  8.0  45P/Honda-Mrkos-Pajdusakova                              MPC
                0022P         2028 06 26.9135  1.320023  0.596325  166.6540  119.8735    5.2564  20261211   3.0 10.4  22P/Kopff                                                MPC
                CK26C010  2028 11  6.8382  1.152206  1.000026  310.7162    3.6218   99.5721  20261211  -1.3  6.1  C/2026 C1 (Tsuchinshan)                                  MPC
                0019P         2028 12 11.7293  1.308650  0.637392  352.0203   74.2127   29.2994  20261211  10.4  4.0  19P/Borrelly                                             MPC
                0001P         2061 07 30.2986  0.570738  0.968042  112.1110   59.2099  162.1984  20261211   5.5  3.2  1P/Halley                                                MPC
                """;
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
