package org.iHarwood;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * The Historical Data card offers exactly the metrics {@link HistoryService} can graph,
 * and every one of them has a label in each dashboard language.
 */
class HistoryMetricOptionsTest {

    private static final String[] LANGUAGES = {"de", "en", "es", "fr", "pt"};

    @Test
    void metricSelectListsEveryHistoryMetric() throws IOException {
        String html = read("static/index.html");
        int start = html.indexOf("id=\"metric-select\"");
        int end = html.indexOf("</select>", start);
        Matcher option = Pattern.compile("<option value=\"([A-Za-z0-9]+)\"").matcher(html.substring(start, end));
        Set<String> offered = new TreeSet<>();
        while (option.find()) {
            offered.add(option.group(1));
        }
        assertEquals(new TreeSet<>(HistoryService.ALLOWED_METRICS), offered);
        assertFalse(html.substring(start, end).contains("\"None"), "stray None token in an <option>");
    }

    @Test
    void everyHistoryMetricIsTranslated() throws IOException {
        String i18n = read("static/i18n.js");
        for (String language : LANGUAGES) {
            int start = i18n.indexOf("\n \"" + language + "\": {");
            assertNotEquals(-1, start, "no " + language + " block");
            int end = nextLanguage(i18n, start);
            String block = i18n.substring(start, end);
            Set<String> missing = new HashSet<>();
            for (String metric : HistoryService.ALLOWED_METRICS) {
                if (!block.contains("\"m_" + metric + "\":")) {
                    missing.add(metric);
                }
            }
            assertEquals(Set.of(), missing, "missing m_ labels in " + language);
        }
    }

    /** Start of the language block after {@code from}, or the end of the file. */
    private static int nextLanguage(String i18n, int from) {
        int end = i18n.length();
        for (String other : LANGUAGES) {
            int at = i18n.indexOf("\n \"" + other + "\": {", from + 1);
            if (at > from && at < end) {
                end = at;
            }
        }
        return end;
    }

    private static String read(String resource) throws IOException {
        try (InputStream in = HistoryMetricOptionsTest.class.getClassLoader().getResourceAsStream(resource)) {
            assertNotNull(in, resource);
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
