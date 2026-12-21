package org.iHarwood.visits;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

import java.time.Instant;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class VisitRecordTest {

    private static final String CHROME_WINDOWS = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
            + "(KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36";
    private static final String SAFARI_IPHONE = "Mozilla/5.0 (iPhone; CPU iPhone OS 18_1 like Mac OS X) "
            + "AppleWebKit/605.1.15 (KHTML, like Gecko) Version/18.1 Mobile/15E148 Safari/604.1";
    private final VisitorIds ids = new VisitorIds();
    private final Instant now = Instant.parse("2026-12-04T10:15:30Z");

    private MockHttpServletRequest cloudflareRequest(String ua) {
        MockHttpServletRequest r = new MockHttpServletRequest("POST", "/api/visit");
        r.setRemoteAddr("172.18.0.5");                       // the tunnel container
        r.addHeader("User-Agent", ua);
        r.addHeader("Host", "orbitly.example.com");
        r.addHeader("CF-Connecting-IP", "81.2.69.160");
        r.addHeader("CF-IPCountry", "gb");
        r.addHeader("cf-ipcity", "London");
        r.addHeader("cf-region", "England");
        r.addHeader("cf-ipcontinent", "EU");
        r.addHeader("cf-timezone", "Europe/London");
        return r;
    }

    @Test
    void aCloudflareVisitHasTimeLocationAndDeviceButNoIpOrUserAgent() {
        Map<String, Object> body = new HashMap<>(Map.of("event", "reload", "path", "/", "screen", "1920x1080",
                "viewport", "1280x720", "lang", "en-GB", "tz", "Europe/London", "theme", "dark",
                "graphic", "animated", "units", "km", "referrer", "https://www.google.com/search?q=orbitly"));
        body.put("night", true);
        VisitRecord v = VisitRecord.from(cloudflareRequest(CHROME_WINDOWS), body, ids, now);
        Map<String, Object> f = v.fields();
        assertEquals("reload", v.event());
        assertEquals("2026-12-04T10:15:30Z", f.get("time"));
        assertEquals("GB", f.get("country"));
        assertEquals("London", f.get("city"));
        assertEquals("England", f.get("region"));
        assertEquals("EU", f.get("continent"));
        assertEquals("Chrome", f.get("browser"));
        assertEquals("Windows", f.get("os"));
        assertEquals("desktop", f.get("device"));
        assertEquals("google.com", f.get("referrer"));          // the host only
        assertEquals("orbitly.example.com", f.get("host"));      // the address the site was opened on
        assertEquals("1920x1080", f.get("screen"));
        assertEquals("en-GB", f.get("language"));
        assertEquals(true, f.get("night"));
        assertEquals(16, ((String) f.get("visitor")).length());
        String all = f.toString();
        assertFalse(all.contains("81.2.69.160"), "no IP address");
        assertFalse(all.contains("Mozilla"), "no full user agent");
        assertFalse(all.contains("q=orbitly"), "no referrer path or query");
    }

    @Test
    void theSameVisitorKeepsTheirIdForTheDayAndDifferentVisitorsDiffer() {
        String a = (String) VisitRecord.from(cloudflareRequest(CHROME_WINDOWS), Map.of(), ids, now).fields().get("visitor");
        String again = (String) VisitRecord.from(cloudflareRequest(CHROME_WINDOWS), Map.of(), ids, now).fields().get("visitor");
        String phone = (String) VisitRecord.from(cloudflareRequest(SAFARI_IPHONE), Map.of(), ids, now).fields().get("visitor");
        assertEquals(a, again);
        assertNotEquals(a, phone);
        // A new day, a new salt: yesterday's ID can't be linked to today's.
        assertNotEquals(ids.idFor("81.2.69.160", CHROME_WINDOWS, LocalDate.of(2026, 12, 4)),
                ids.idFor("81.2.69.160", CHROME_WINDOWS, LocalDate.of(2026, 12, 5)));
    }

    @Test
    void homeNetworkVisitsAreLocalAndJunkFromThePageIsDropped() {
        MockHttpServletRequest r = new MockHttpServletRequest("POST", "/api/visit");
        r.setRemoteAddr("192.168.86.20");
        r.addHeader("User-Agent", SAFARI_IPHONE);
        r.addHeader("Host", "192.168.86.101:8081");
        Map<String, Object> body = Map.of("event", "<script>", "screen", "999999x1; DROP", "lang", "x".repeat(50),
                "theme", "Dark Theme!", "referrer", "http://192.168.86.101:8081/", "path", "/" + "a".repeat(500));
        Map<String, Object> f = VisitRecord.from(r, body, ids, now).fields();
        assertEquals("local", f.get("country"));
        assertEquals("", f.get("city"));
        assertEquals("load", f.get("event"));
        assertEquals("", f.get("screen"));
        assertEquals("", f.get("language"));
        assertEquals("", f.get("theme"));
        assertEquals("", f.get("referrer"));                    // a link from this site itself
        assertEquals("192.168.86.101", f.get("host"));          // the port is dropped
        assertEquals(200, ((String) f.get("path")).length());
        assertEquals("iOS", f.get("os"));
        assertEquals("mobile", f.get("device"));
        assertEquals("Safari", f.get("browser"));
    }

    @Test
    void countryOfMatchesTheVisitRecord() {
        assertEquals("GB", VisitRecord.countryOf(cloudflareRequest(CHROME_WINDOWS)));
        MockHttpServletRequest local = new MockHttpServletRequest("GET", "/api/data");
        local.setRemoteAddr("192.168.86.20");
        assertEquals("local", VisitRecord.countryOf(local));
        MockHttpServletRequest unknown = new MockHttpServletRequest("GET", "/api/data");
        unknown.setRemoteAddr("203.0.113.8");
        unknown.addHeader("CF-IPCountry", "XX");
        assertEquals("unknown", VisitRecord.countryOf(unknown));
    }

    @Test
    void theHostIsNormalisedAndJunkIsDropped() {
        assertEquals("getorbitly.app", VisitRecord.siteHost("getorbitly.app"));
        assertEquals("getorbitly.app", VisitRecord.siteHost("WWW.GetOrbitly.app:443"));
        assertEquals("localhost", VisitRecord.siteHost("localhost:8080"));
        assertEquals("", VisitRecord.siteHost(""));
        assertEquals("", VisitRecord.siteHost("evil.com/<script>"));
        assertEquals("", VisitRecord.siteHost("a..b"));
        assertEquals("", VisitRecord.siteHost("a".repeat(101)));
    }

    @Test
    void botsAreNotCounted() {
        MockHttpServletRequest r = cloudflareRequest("Mozilla/5.0 (compatible; Googlebot/2.1; +http://www.google.com/bot.html)");
        assertNull(VisitRecord.from(r, Map.of(), ids, now));
        assertNull(VisitRecord.from(cloudflareRequest("curl/8.5.0"), Map.of(), ids, now));
        assertNull(VisitRecord.from(cloudflareRequest(""), Map.of(), ids, now));
    }

    @Test
    void browsersAndDevicesAreRecognised() {
        assertEquals(new UserAgents.Agent("Edge", "Windows", "desktop", false), UserAgents.parse(CHROME_WINDOWS + " Edg/131.0"));
        assertEquals(new UserAgents.Agent("Firefox", "Linux", "desktop", false),
                UserAgents.parse("Mozilla/5.0 (X11; Linux x86_64; rv:133.0) Gecko/20100101 Firefox/133.0"));
        assertEquals(new UserAgents.Agent("Chrome", "Android", "mobile", false),
                UserAgents.parse("Mozilla/5.0 (Linux; Android 15; Pixel 9) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0 Mobile Safari/537.36"));
        assertEquals(new UserAgents.Agent("Chrome", "Android", "tablet", false),
                UserAgents.parse("Mozilla/5.0 (Linux; Android 14; SM-X710) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0 Safari/537.36"));
        assertEquals(new UserAgents.Agent("Safari", "macOS", "desktop", false),
                UserAgents.parse("Mozilla/5.0 (Macintosh; Intel Mac OS X 14_7) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/18.1 Safari/605.1.15"));
    }
}
