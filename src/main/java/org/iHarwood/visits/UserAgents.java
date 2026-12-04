package org.iHarwood.visits;

import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Just enough of the User-Agent header for visit stats: the browser, operating system and kind
 * of device, and whether it is a bot. The full user agent is never sent on.
 */
public final class UserAgents {

    private UserAgents() {}

    public record Agent(String browser, String os, String device, boolean bot) {}

    private static final Pattern BOT = Pattern.compile(
            "bot|crawl|spider|slurp|curl|wget|python-requests|httpclient|okhttp|go-http|java/|headless|"
                    + "lighthouse|pingdom|uptime|monitor|preview|facebookexternalhit|scrapy", Pattern.CASE_INSENSITIVE);

    public static Agent parse(String userAgent) {
        String ua = userAgent == null ? "" : userAgent;
        String l = ua.toLowerCase(Locale.ROOT);
        boolean bot = ua.isBlank() || BOT.matcher(ua).find();

        String browser;
        if (l.contains("edg/") || l.contains("edga/") || l.contains("edgios/")) browser = "Edge";
        else if (l.contains("opr/") || l.contains("opera")) browser = "Opera";
        else if (l.contains("samsungbrowser")) browser = "Samsung Internet";
        else if (l.contains("firefox") || l.contains("fxios")) browser = "Firefox";
        else if (l.contains("crios") || l.contains("chrome") || l.contains("chromium")) browser = "Chrome";
        else if (l.contains("safari")) browser = "Safari";
        else browser = "Other";

        String os;
        if (l.contains("windows")) os = "Windows";
        else if (l.contains("iphone") || l.contains("ipod")) os = "iOS";
        else if (l.contains("ipad")) os = "iPadOS";
        else if (l.contains("android")) os = "Android";
        else if (l.contains("cros")) os = "ChromeOS";
        else if (l.contains("mac os x") || l.contains("macintosh")) os = "macOS";
        else if (l.contains("linux")) os = "Linux";
        else os = "Other";

        String device;
        if (l.contains("ipad") || l.contains("tablet") || (l.contains("android") && !l.contains("mobile"))) device = "tablet";
        else if (l.contains("mobi") || l.contains("iphone") || l.contains("android")) device = "mobile";
        else device = "desktop";

        return new Agent(browser, os, device, bot);
    }
}
