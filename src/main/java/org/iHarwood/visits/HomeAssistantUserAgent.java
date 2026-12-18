package org.iHarwood.visits;

import java.util.regex.Pattern;

/**
 * The Orbitly Home Assistant integration polls with
 * {@code User-Agent: OrbitlyHomeAssistant/<version> (+https://getorbitly.app)}.
 * Only a short, safe version token is kept. Anything else that still uses the prefix is counted
 * as {@code unknown}, and the raw token is dropped.
 */
public final class HomeAssistantUserAgent {

    public static final String PREFIX = "OrbitlyHomeAssistant/";
    static final String UNKNOWN = "unknown";

    /** Versions Home Assistant actually reports, including local builds such as {@code 1.2.0+local1}. */
    private static final Pattern VERSION = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._+-]{0,31}");

    private HomeAssistantUserAgent() {}

    /** The integration version, or null when this is not the Home Assistant client. */
    public record Parsed(String version) {}

    public static Parsed parse(String userAgent) {
        if (userAgent == null) return null;
        String trimmed = userAgent.strip();
        if (!trimmed.startsWith(PREFIX)) return null;
        String rest = trimmed.substring(PREFIX.length());
        int space = rest.indexOf(' ');
        String token = (space < 0 ? rest : rest.substring(0, space)).strip();
        if (!VERSION.matcher(token).matches()) return new Parsed(UNKNOWN);
        return new Parsed(token);
    }
}
