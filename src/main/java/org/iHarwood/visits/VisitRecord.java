package org.iHarwood.visits;

import jakarta.servlet.http.HttpServletRequest;

import java.net.InetAddress;
import java.net.URI;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * One page load or refresh, as sent to Grafana: when, an anonymous visitor ID, where from
 * (Cloudflare's location headers) and what with. No IP address and no full user agent.
 *
 * @param time   when the server received it
 * @param event  "load" (a new visit), "reload" (a refresh) or "back_forward"
 * @param fields the record's fields, in order, ready to be written as one JSON log line
 */
public record VisitRecord(Instant time, String event, Map<String, Object> fields) {

    static final Set<String> EVENTS = Set.of("load", "reload", "back_forward");
    private static final Pattern SIZE = Pattern.compile("\\d{1,5}x\\d{1,5}");
    private static final Pattern LANG = Pattern.compile("[A-Za-z]{2,3}(-[A-Za-z0-9]{1,8}){0,3}");
    private static final Pattern TZ = Pattern.compile("[A-Za-z0-9_+\\-/]{1,64}");
    private static final Pattern WORD = Pattern.compile("[a-z0-9_-]{1,20}");
    private static final Pattern HOST = Pattern.compile("[a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?(\\.[a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?)*");

    /**
     * The record for a request to {@code /api/visit} with the page's {@code body}, or null for a
     * bot (crawlers, monitors and scripts are not counted).
     */
    public static VisitRecord from(HttpServletRequest request, Map<String, Object> body, VisitorIds ids, Instant now) {
        String userAgent = header(request, "User-Agent");
        UserAgents.Agent agent = UserAgents.parse(userAgent);
        if (agent.bot()) return null;

        String ip = clientIp(request);
        String event = text(body, "event");
        if (!EVENTS.contains(event)) event = "load";

        Map<String, Object> f = new LinkedHashMap<>();
        f.put("time", now.toString());
        f.put("event", event);
        f.put("visitor", ids.idFor(ip, userAgent));
        // Location: Cloudflare adds these (CF-IPCountry always; the rest with the "Add visitor
        // location headers" managed transform). Without Cloudflare: "local" on the home network.
        f.put("country", countryOf(request));
        f.put("region", clip(header(request, "cf-region"), 80));
        f.put("city", clip(header(request, "cf-ipcity"), 80));
        f.put("continent", clip(header(request, "cf-ipcontinent"), 4));
        f.put("timezone", match(header(request, "cf-timezone"), TZ));
        // Device, from the user agent
        f.put("browser", agent.browser());
        f.put("os", agent.os());
        f.put("device", agent.device());
        // Which address the page was opened on (getorbitly.app, an older domain, the NAS's own address)
        f.put("host", siteHost(header(request, "Host")));
        // From the page
        f.put("path", clip(text(body, "path"), 200));
        f.put("referrer", referrerHost(text(body, "referrer"), header(request, "Host")));
        f.put("language", match(text(body, "lang"), LANG));
        f.put("browser_timezone", match(text(body, "tz"), TZ));
        f.put("screen", match(text(body, "screen"), SIZE));
        f.put("viewport", match(text(body, "viewport"), SIZE));
        f.put("theme", match(text(body, "theme"), WORD));
        f.put("graphic", match(text(body, "graphic"), WORD));
        f.put("units", match(text(body, "units"), WORD));
        f.put("night", Boolean.TRUE.equals(body.get("night")));
        f.put("installed_app", Boolean.TRUE.equals(body.get("standalone")));
        return new VisitRecord(now, event, f);
    }

    /**
     * Cloudflare's {@code CF-IPCountry} (upper case), or {@code local} on a private address, or
     * {@code unknown}. The address itself is not returned.
     */
    static String countryOf(HttpServletRequest request) {
        String country = header(request, "CF-IPCountry").toUpperCase(Locale.ROOT);
        boolean local = isPrivate(clientIp(request));
        return !country.isEmpty() && !"XX".equals(country) ? country : local ? "local" : "unknown";
    }

    /** The visitor's address: Cloudflare's, then a proxy's, then the connection's. */
    static String clientIp(HttpServletRequest request) {
        String cf = header(request, "CF-Connecting-IP");
        if (!cf.isEmpty()) return cf;
        String forwarded = header(request, "X-Forwarded-For");
        if (!forwarded.isEmpty()) return forwarded.split(",")[0].trim();
        String remote = request.getRemoteAddr();
        return remote == null ? "" : remote;
    }

    static boolean isPrivate(String ip) {
        if (ip.isEmpty() || !ip.matches("[0-9a-fA-F:.]+")) return false;   // only parse literal addresses
        try {
            InetAddress a = InetAddress.getByName(ip);
            return a.isLoopbackAddress() || a.isSiteLocalAddress() || a.isLinkLocalAddress()
                    || (a.getAddress().length == 16 && (a.getAddress()[0] & 0xfe) == 0xfc);   // IPv6 unique local
        } catch (Exception e) {
            return false;
        }
    }

    /** The site's host name from the Host header: lower case, without the port or "www.", "" if not a host name. */
    static String siteHost(String hostHeader) {
        String host = hostHeader.toLowerCase(Locale.ROOT).replaceFirst(":\\d+$", "");
        if (host.startsWith("www.")) host = host.substring(4);
        return host.length() <= 100 && HOST.matcher(host).matches() ? host : "";
    }

    /** Only the referring site's host, and nothing when it is this site. */
    static String referrerHost(String referrer, String ownHost) {
        if (referrer.isEmpty()) return "";
        try {
            String host = URI.create(referrer).getHost();
            if (host == null) return "";
            host = host.toLowerCase(Locale.ROOT);
            String own = ownHost.toLowerCase(Locale.ROOT).replaceFirst(":\\d+$", "");
            if (host.startsWith("www.")) host = host.substring(4);
            if (own.startsWith("www.")) own = own.substring(4);
            return host.equals(own) ? "" : clip(host, 100);
        } catch (IllegalArgumentException e) {
            return "";
        }
    }

    private static String header(HttpServletRequest request, String name) {
        String v = request.getHeader(name);
        return v == null ? "" : v.trim();
    }

    private static String text(Map<String, Object> body, String key) {
        Object v = body.get(key);
        return v instanceof String s ? s.trim() : "";
    }

    private static String match(String value, Pattern pattern) {
        return pattern.matcher(value).matches() ? value : "";
    }

    private static String clip(String value, int max) {
        String clean = value.replaceAll("\\p{Cntrl}", "");
        return clean.length() > max ? clean.substring(0, max) : clean;
    }
}
