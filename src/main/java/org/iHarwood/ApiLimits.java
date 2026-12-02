package org.iHarwood;

/**
 * Bounds for the history HTTP API. The dashboard's longest preset asks for 3,650 points
 * (five years of the twice-daily schedule), so the cap sits above that and still refuses
 * an unbounded dump of the collection. MCP history stays at its own 500-point cap.
 */
public final class ApiLimits {

    /** Newest points returned by {@code GET /api/history} when {@code limit} is omitted. */
    public static final int HISTORY_DEFAULT_POINTS = 60;

    /** Compile-time twin of {@link #HISTORY_DEFAULT_POINTS} for {@code @RequestParam.defaultValue}. */
    public static final String HISTORY_DEFAULT_POINTS_PARAM = "60";

    /**
     * Hard cap for {@code GET /api/history} and {@code GET /api/history/export}.
     * Covers every dashboard preset except the old unbounded "all", which now means this many newest points.
     */
    public static final int HISTORY_MAX_POINTS = 10_000;

    /** Points returned by export when {@code limit} is omitted: the cap, not the whole collection. */
    public static final int EXPORT_DEFAULT_POINTS = HISTORY_MAX_POINTS;

    /** Compile-time twin of {@link #EXPORT_DEFAULT_POINTS} for {@code @RequestParam.defaultValue}. */
    public static final String EXPORT_DEFAULT_POINTS_PARAM = "10000";

    public static final long POPULATE_DEFAULT_DAYS = 30;

    /** Compile-time twin of {@link #POPULATE_DEFAULT_DAYS} for {@code @RequestParam.defaultValue}. */
    public static final String POPULATE_DEFAULT_DAYS_PARAM = "30";

    /**
     * Largest {@code days} accepted by {@code POST /api/history/populate}.
     * 1900-01-01 through 2100-12-31 is about 73,400 days; this leaves headroom for that
     * whole window and rejects unbounded values. Dates before 1900-01-01 are still trimmed.
     */
    public static final long POPULATE_MAX_DAYS = 80_000;

    private ApiLimits() {
    }
}
