# Orbitly (MoonPhase)

Orbitly is a Java Spring Boot application that calculates astronomical data including moon phases, planetary distances, light travel times, and solstice timings. It runs as a scheduled background task, pushes updates to an [Awtrix](https://awtrixdocs.blueforcer.de/) device, and optionally serves a live web dashboard accessible in any browser.

**Try it live: [getorbitly.app](https://getorbitly.app)**

**Support Orbitly:** [GitHub Sponsors](https://github.com/sponsors/jamieharwood) · [Ko-fi](https://ko-fi.com/jamieharwood)

## Features

The application performs the following calculations on a configurable schedule (default: once a day at 00:00 UTC):

### Moon Phase
- Calculates the current moon phase, age (days since new moon), and illumination percentage.
- Displays an ASCII art representation of the moon in the logs.
- Sends the moon phase name, illumination %, and days until next full moon to the Awtrix device.

### Solar System Distances
- **Sun–Earth**: Current distance in AU with annual min/max comparison.
- **Earth–Mars**: Current distance in AU with annual min/max comparison.
- **Earth–Jupiter**: Current distance in AU with annual min/max comparison.
- **Earth–Saturn**: Current distance in AU with annual min/max comparison.
- **Moon**: Current distance in km with annual min/max comparison.

### Deep Space Probes
- **Voyager 1 & 2**: Distance from Earth in AU, integrated from JPL Horizons state vectors.
- **New Horizons**: Distance from Earth in AU, integrated from a JPL Horizons state vector.
- **James Webb Space Telescope**: Current distance from Earth in km, fetched live from JPL Horizons (unavailable for historical dates).

### Light Travel Times
- All times measured from the Sun, ordered by distance: Sun→Mercury, Sun→Venus, Sun→Earth, Sun→Mars, Sun→Jupiter, Sun→Saturn, Sun→Uranus, Sun→Neptune, Sun→Pluto, Sun→Voyager 2, Sun→Voyager 1.

### Earth
- Current orbital speed in km/s and km/h.
- Daylight hours, approximate sunrise and sunset times (UTC) for a configurable latitude/longitude (default: 51.4769° N, 0.0° E — Greenwich).
- Current axial tilt in degrees (IAU obliquity formula, currently ~23.436°).
- **Aurora geomagnetic activity**: Current Kp index from NOAA Space Weather Services (0–9 scale).

### LEO (Low Earth Orbit)
Live data fetched from the [TLE API](https://tle.ivanstanojevic.me/) on every scheduled run:
- **ISS altitude**: Derived from live TLE data via Kepler's third law.
- **Tiangong altitude**: Derived from live TLE data (Tianhe core module).
- **Hubble altitude**: Derived from live TLE data.
- **Starlink satellites**: Count of active Starlink TLE entries.
- **Amazon Kuiper satellites**: Count of active Kuiper TLE entries.
- **Total in orbit**: Count of all catalogued objects queried directly from the TLE API (not just Starlink + Kuiper).
- **ISS crew**: Number of people currently aboard the ISS.
- **People in space**: Total count and per-spacecraft breakdown of all humans in space.

### Upcoming Events
- Days until next Summer Solstice, Winter Solstice, Perihelion, and Aphelion.

### Awtrix Integration
- Checks connectivity to the Awtrix device at startup.
- Pushes all metrics to the `/api/custom` endpoint on the configured Awtrix server.
- Aurora Kp index is pushed on every run; the label is prefixed with `⚡` during a geomagnetic storm (Kp ≥ 5).

---

## Accuracy

Calculations are checked against [JPL Horizons](https://ssd.jpl.nasa.gov/horizons/) by `EphemerisAccuracyTest`:

| Quantity | Method | Typical error vs Horizons |
|---|---|---|
| Planet distances (Sun and Earth) | JPL Keplerian element tables, full 3-D Kepler solution | ≤ 0.03 AU (≤ 0.2 %) |
| Moon distance | Lunar orbit plus principal perturbations | ≤ ~600 km |
| Moon illumination / phase | True Sun–Moon elongation | < 0.1 %; new/full moon within minutes |
| Voyager 1 & 2, New Horizons | Two-body integration from Horizons state vectors (2026) | ≤ 0.02 AU, 2020–2035 |
| James Webb | Live JPL Horizons query | exact (live only) |

## Web Dashboard

Orbitly includes an optional live web dashboard that displays all computed metrics in a browser, updated in real time via Server-Sent Events (SSE) whenever the scheduled calculation cycle completes. The public instance runs at [https://getorbitly.app](https://getorbitly.app).

![Orbitly Dashboard](dashboard.png)

The dashboard is **enabled by default** and accessible at `http://localhost:8080/` (or the configured port).

---

### Header

The sticky header holds just the menu:

| Control | Description |
|---|---|
| **☰ Menu** | Opens the settings panel (below). Settings apply straight away and leave it open; an action, a click outside or Escape closes it. |

The menu's panel contains:

| Setting | Description |
|---|---|
| **Theme** | Swatches for Classic, Light, Monochrome, Mission Blue, Sky, Neon, Daylight, Indigo, Copper and Gold (the same palettes and names as the Orbitly apps). A theme saved under its earlier name carries over. |
| **Night mode** | Red on black for stargazing, like the Orbitly apps: no blue or green light, so dark-adapted eyes keep their sensitivity. It replaces the theme while on (the theme comes back when it's off) and covers everything on the page, the animated moon, flybys, emoji and chart included. |
| **Distance units** | AU / km / mi — switches Solar System and Deep Space distances between Astronomical Units, kilometres and miles. Near-Earth values (Moon, stations, JWST) stay in km, or switch to miles. |
| **Language** | English, German, Spanish, French or Portuguese. Defaults to the browser language. The translations are shared with the Orbitly Android app. |
| **Flybys** | Switches for the animated moon's extras: **Planets** (the rocket's trips to the planets, Pluto and the space probes; tours and the catch tower carry on), **Satellites** (ISS, Tiangong, Hubble, Starlink and Kuiper passes) and **Sky events** (meteor showers and eclipses on their days). All on by default. |
| **Notifications** | Switch for browser notifications of aurora storms and full moon events (see [Browser Notifications](#browser-notifications)). Shown where the browser supports them; to turn them off again, use the browser's site settings. |
| **⇩ Install App** | Appears on supported browsers — installs the PWA to the desktop or home screen. |
| **☕ Support Orbitly on Ko-fi** | Opens Orbitly's [Ko-fi page](https://ko-fi.com/F1F24JHIW) in a new tab. |
| **♥ Sponsor Orbitly on GitHub** | Opens [GitHub Sponsors](https://github.com/sponsors/jamieharwood) in a new tab. |
| **✉ Send feedback** | Opens an email to feedback@greenlarma.com in the visitor's mail app, with the subject "Orbitly feedback". |
| **🔒 Advanced** | **↻ Refresh**, **Populate Past** and **Reset Data**, locked behind the admin key (see `ADMIN_API_KEY` below). Enter the key once to unlock them; the browser remembers it until **Lock** or until the server refuses it. |

Choices are saved to `localStorage`.

---

### Dashboard Cards

#### 🌙 Moon Phase
The hero card: a large moon graphic with the illumination percentage and phase name, a lunar-cycle progress bar, a strip of the eight phases with today's highlighted, and the next new and full moon. Use the **ASCII / Animated** switch in the card header to choose the graphic; your choice is remembered in the browser.

- **ASCII** — the server-generated ASCII art rendering of the current phase.
- **Animated** (default) — a canvas-rendered moon with craters and maria, a shadowed terminator matching the live illumination and age, and a twinkling starfield. A moon base sits on the surface while a rocket repeatedly lands beside it, kicking up dust. The phase is synced to each server snapshot and then advances in real time between updates. Star colours adapt to light themes.
  - **Outings** — every minute or so the rocket leaves its landing loop and flies out over the whole page: a loop around the screen, a catch tower that rises in the corner to catch it and launch it again, Mars (an orbit and a landing), a flyby of any other planet or Pluto, or a visit to the James Webb Space Telescope, Voyager 1 or 2 or New Horizons. It passes behind planets on the far side of its orbit.
  - **Near-Earth passes** — now and then the ISS, Tiangong, Hubble, or a train of Starlink or Amazon Kuiper satellites drifts across the page, drawn from above with their real layouts.
  - **Sky Calendar days** — meteors streak across the page for two nights either side of a shower's peak (more for busier showers, fewer under a bright Moon); on a lunar eclipse day the Earth's shadow sweeps across the moon, turning it coppery red for a total eclipse; on a solar eclipse day the Sun slides behind the moon, showing the corona at totality or a bright ring for an annular eclipse.
  - All of this follows the Orbitly desktop app, never blocks clicks, and is switched off when the system asks for reduced motion.

Details:
- **Illumination** — percentage of the visible surface lit by the Sun, shown large under the graphic.
- **Lunar cycle** — "Day N of 29.5" with a progress bar, from the moon's age.
- **Next new moon** — date and days remaining, from the true Sun–Moon geometry (within minutes of published times).
- **Next full moon** — date and days remaining, calculated the same way.
- **Distance** — current Earth–Moon distance in km (or mi when the mi unit is selected).
- **Next moonrise / moonset** — at the configured latitude and longitude, in the browser's local time; "+1" marks the next day. Calculated with the same lunar model as the Orbitly Android app (within a few minutes of published tables).

#### ☀️ Solar System
A table of all nine planets from Mercury to Pluto, each showing:
- **Distance** from the Sun (heliocentric), respecting the active unit selector (AU to 3 decimals).
- **Light travel time** from the Sun to that planet.

#### 🌍 Earth
| Row | Description |
|---|---|
| Orbital Speed | Current speed in km/s |
| Speed (km/h) | Same speed in km/h |
| Daylight Hours | Hours of daylight at the configured latitude |
| Sunrise (UTC~) | Approximate sunrise time in UTC |
| Sunset (UTC~) | Approximate sunset time in UTC |
| Axial Tilt | Earth's current axial tilt in degrees |

#### Aurora and solar activity
Under the Earth card, the aurora strip and the solar activity card sit side by side. On a narrow screen they stack.

| Panel | What it shows |
|---|---|
| Aurora & space weather | The latest Kp with its activity label, the three-hour bars, the G-scale outlook, and solar-wind Bz, speed, and density. `GET /api/space-weather` and `GET /api/aurora/oval`. |
| Solar activity | The current GOES X-ray flare class (A–X, with the numeric scale) and the 24-hour peak, a log-scale sparkline, the latest monthly sunspot number, and a CME-en-route note when NASA DONKI reports an Earth-directed CME that has not arrived yet. `GET /api/solar-activity`. With `NASA_API_KEY` unset, the flare class and sunspot number still show and the CME note stays hidden. |

#### 📅 Upcoming Events
A table of the four next orbital events — Summer Solstice, Winter Solstice, Perihelion, and Aphelion — sorted in ascending order by days remaining.

#### 🌠 Meteor Showers & Eclipses
The next eight sky events, soonest first: the peaks of the twelve major annual meteor showers (with the peak hourly rate and how much of the Moon is lit that night) and the solar and lunar eclipses to 2030, with where they can be seen. Served by `GET /api/sky-events` (`?count=` up to 40; `?from=YYYY-MM-DD` to start on another day).

#### 🛰️ Near Earth
Everything in Earth orbit, in three sections. Altitudes are always shown in km (or mi), never AU.

| Section | Rows |
|---|---|
| Stations & telescopes | ISS, Tiangong (Tianhe core) and Hubble altitudes, from live TLE data via Kepler's third law |
| Constellations | Active Starlink and Amazon Kuiper TLE entries, plus total catalogued objects when the TLE API provides it |
| People in space | Everyone currently in space, per spacecraft, with the total in the header. Spacecraft docked to the ISS are marked **★**, and a footnote gives the ISS crew count. |

#### 🚀 Deep Space
- **James Webb** — distance from Earth (at L2), in km (or mi).
- **Voyager 1 & 2** and **New Horizons** — distance from Earth, respecting the unit selector (AU to 1 decimal).

#### 📊 Historical Data
Requires MongoDB (see Configuration). Controls:
- **Metric selector** — grouped dropdown covering all graphable metrics (see table below).
- **Date range** — 7 / 14 / 30 / 90 / 365 days, 2 / 5 years, or all stored points.
- **Graph type** — *Timeline* (line over time) or *Monthly by year* (one bar per year for each month, newest 8 years, with a dashed average over every complete month). Daylight is shown as monthly totals; other metrics as monthly averages. The chosen type, metric and range are remembered per browser.
- **↓ CSV** — downloads the currently displayed metric and range as a CSV file.

The chart is a Chart.js line graph, updated automatically via SSE after each calculation cycle. If MongoDB is not configured, the card is hidden.

#### Footer
Shows the refresh schedule, when the data was last updated, a Ko-fi "Buy Me a Coffee" badge (opens [ko-fi.com/F1F24JHIW](https://ko-fi.com/F1F24JHIW) in a new tab), a GitHub Sponsors button ([github.com/sponsors/jamieharwood](https://github.com/sponsors/jamieharwood); GitHub embeds it, and it opens the Sponsors page in the same tab), and a "Get it from the Snap Store" badge linking to [snapcraft.io/orbitly](https://snapcraft.io/orbitly), the Orbitly desktop app (the dark badge on dark themes, the light one on Light, Mission Blue and Daylight). The three sit together.

---

### Manual Refresh

The **↻ Refresh** option in the menu's Advanced section triggers an immediate recalculation of the live values (dashboard and Awtrix) without waiting for the next scheduled run. It does not add to history: only the scheduled runs do. The dashboard spinner remains active until the SSE update arrives with the new data. Clicking Refresh while one is already in progress returns a `429` response and shows a toast notification — duplicate runs are not queued.

---

### Historical Graph

A data point is saved to MongoDB on every scheduled run, and only then. The cron fires **once a day at 00:00 UTC**, so there is one point per day. The calculation when the app starts and manual refreshes update the live dashboard only, so history holds just the scheduled points (plus anything added on purpose with **Populate Past**).

The metric dropdown covers all computed numeric metrics:

| Category | Metrics |
|---|---|
| Moon | Illumination (%), Age (days), Distance (km), Days Until Full Moon, Daylight Hours |
| Solar System | Sun, Mercury, Venus, Mars, Jupiter, Saturn, Uranus, Neptune, Pluto distances (AU); Voyager 1 & 2 heliocentric distances |
| Deep Space Probes | Voyager 1, Voyager 2, New Horizons (AU) |
| Earth | Orbital speed (km/s and km/h), Axial Tilt (°), Aurora Kp Index |
| LEO | ISS & Tiangong & Hubble altitudes (km); Starlink, Kuiper, Total counts; ISS crew; Total people in space |
| Upcoming Events | Days until Summer Solstice, Winter Solstice, Perihelion, Aphelion |

History can be automatically pruned by setting `APP_HISTORY_RETENTION_DAYS` (see Configuration). When set, snapshots older than the configured number of days are deleted nightly at 03:00 UTC.

The **📅 Populate Past** option in the hamburger menu backfills historical data for a user-specified number of past days (no upper limit; requests reaching before 1900-01-01 are trimmed to that date) using the deterministic calculation engine. LEO and aurora data cannot be reconstructed historically and will be zero in backfilled records.

---

### Browser Notifications

A **Notifications** switch appears in the ☰ menu on browsers that support the Notifications API. Turn it on once to grant permission. After that, the dashboard will send a browser notification when:

- A **geomagnetic storm** is detected (Kp ≥ 5) — visible aurora may be possible at mid-latitudes.
- The **full moon is tonight** (0 days remaining) or **tomorrow** (1 day remaining).

Notifications are throttled — the same alert will not repeat within 6 hours. Notifications work in both the browser tab and when installed as a PWA.

---

### Installing as an app

The dashboard is a Progressive Web App (PWA). Once the page has loaded:

- **Chrome / Edge (desktop):** an **⇩ Install App** button appears in the header — click it to install as a standalone desktop app.
- **Chrome (Android):** the install button appears in the header, or use the browser's "Add to Home Screen" option.
- **Safari (iOS/macOS):** tap Share → "Add to Home Screen" — uses the dedicated 180×180 touch icon.

The installed app uses a network-first service worker so live data is never stale. All static assets are cached for offline resilience.

> **Note:** The PWA install prompt requires the site to be served over **HTTPS**. On `localhost` it works without TLS for local testing. For production, place the container behind a reverse proxy (e.g. nginx + Let's Encrypt).

---

### Disabling the dashboard (headless mode)

To run without a web server (e.g. on a resource-constrained device), set the following environment variable:

```
SPRING_MAIN_WEB-APPLICATION-TYPE=none
```

---

## Visitor analytics

Every page load or refresh of the dashboard is recorded and, with the settings below, sent to **Grafana Cloud** (Loki), where the included dashboard charts it.

### What is recorded

| Field | Example | Notes |
|---|---|---|
| `time` | `2026-12-04T10:15:30Z` | When the server received it (UTC). |
| `event` | `load`, `reload`, `back_forward` | A new page load, a refresh, or the browser's back/forward. Also a Loki label. |
| `visitor` | `3f9c0a1b7d2e4c58` | Anonymous ID for counting unique visitors: a hash of the IP address and browser with a random salt that changes every day and is never stored. No cookies; the same person gets a new ID the next day. |
| `country`, `region`, `city`, `continent`, `timezone` | `GB`, `England`, `London`, `EU`, `Europe/London` | From Cloudflare (see below). `local` for visits from your own network. |
| `browser`, `os`, `device` | `Chrome`, `Windows`, `desktop` | From the user agent; the full user agent is not kept. |
| `host` | `getorbitly.app` | The address the dashboard was opened on (lower case, no port or `www.`), so visits to different domains can be told apart. |
| `referrer` | `google.com` | The referring site only, not the page or search terms. Empty for direct visits. |
| `language`, `browser_timezone`, `screen`, `viewport` | `en-GB`, `Europe/London`, `1920x1080`, `1280x720` | From the browser. |
| `theme`, `graphic`, `units`, `night`, `installed_app` | `dark`, `animated`, `km`, `false`, `true` | How the dashboard is used. |
| `path` | `/` | |

IP addresses are never sent to Grafana. Bots (crawlers, uptime monitors, `curl`) are not counted, and nothing is sent from a browser that sends *Global Privacy Control* (a legally recognised opt-out; Brave and DuckDuckGo send it by default). The older *Do Not Track* signal is not honoured. The page reports to the neutral path `/api/hello` because VPN apps' tracker blocking and ad blockers drop requests to analytics-looking paths. Each visit is also written to the application log (logger `orbitly.visits`).

### Setting it up

1. **Grafana Cloud credentials.** In the Grafana Cloud portal, open your stack's **Loki → Details**: note the **URL** (e.g. `https://logs-prod-012.grafana.net`) and the **User** (a number). Create an **access policy token** with the `logs:write` scope. Put them in `.env`:
   ```
   GRAFANA_LOKI_URL=https://logs-prod-012.grafana.net
   GRAFANA_LOKI_USER=123456
   GRAFANA_LOKI_API_KEY=glc_…
   ```
   The app batches visits and pushes them every 10 seconds; if Grafana is unreachable they wait in memory (up to 10,000) and go with the next successful push. Without these settings, visits are only logged.
2. **Country and city from Cloudflare.** Visitors must reach the site through Cloudflare (the tunnel in `docker-compose.nas.yml`, or a proxied DNS record). Cloudflare adds the country to every request; for the **city, region and time zone**, turn on **Rules → Transform Rules → Managed Transforms → Add visitor location headers** for your domain.
3. **The dashboard.** In Grafana: **Dashboards → New → Import**, upload [`grafana/orbitly-visitors-dashboard.json`](grafana/orbitly-visitors-dashboard.json) and pick your Grafana Cloud Logs data source. It shows visits, refreshes and unique visitors, visits over time, top countries, cities and referrers, which site (host) visitors used, browsers, systems, devices, languages, themes, installed-app use, and the latest visits.

### Querying it yourself (LogQL)

```logql
# Visits per hour
sum(count_over_time({service_name="orbitly"} [1h]))
# Unique visitors today
count(sum by (visitor) (count_over_time({service_name="orbitly"} | json visitor [1d])))
# Visits by country and city
sum by (country, city) (count_over_time({service_name="orbitly"} | json [$__range]))
```

## REST API

| Method | Endpoint | Description |
|---|---|---|
| `GET` | `/api/data` | Returns the latest `AstronomicalSnapshot` as JSON. `503` if no data yet. |
| `GET` | `/api/events` | SSE stream — emits an `update` event with the full snapshot on every calculation cycle. |
| `POST` | `/api/refresh` | Triggers an immediate recalculation. Returns `202 Accepted` or `429` if one is already running. |
| `GET` | `/api/sky-events?count=N` | The next N meteor shower peaks and eclipses (default 8, 1–40), soonest first, with `kind`, `key`, `name`, `date`, `daysFromToday`, `detail`, and for showers `zhr` and `moonLitPercent`. |
| `GET` | `/api/health` | Returns application health: snapshot availability, history status, and whether a refresh is in progress. |
| `GET` | `/api/history?metric=X&limit=N` | Returns the newest N historical data points for metric X, oldest first. `limit` must be 1–10000 (default 60). `0` is no longer "all" and returns 400. |
| `GET` | `/api/history/monthly?metric=X` | One value per calendar month across all stored history (`year`, `month`, `value`, `days`, `daysInMonth`): totals for daylight, averages otherwise. |
| `GET` | `/api/history/export?metric=X&limit=N` | Downloads history as a CSV file. `limit` must be 1–10000; omitting it returns the newest 10000 points (the cap), not the whole collection. |
| `POST` | `/api/history/populate?days=N` | Backfills one snapshot per day for the past N days (`1`–`80000`, default 30), trimmed to 1900-01-01. Runs asynchronously. Returns 400 outside that range and 429 if a populate is already running. Repeated runs upsert by timestamp, so they do not insert duplicate rows. |
| `DELETE` | `/api/history` | Deletes all stored snapshots. |
| `POST` | `/api/hello` | Records a page load or refresh for [visitor analytics](#visitor-analytics); the dashboard calls it. Always `204`. (`/api/visit`, the old name, is still accepted.) |

### Health response example

```json
{
  "status": "UP",
  "dataAvailable": true,
  "lastUpdated": "2026-06-19T00:00:00",
  "historyEnabled": true,
  "components": {
    "snapshot": "UP",
    "history": "UP",
    "refreshRunning": false
  }
}
```

---

## MCP Server (AI agents)

The app runs a [Model Context Protocol](https://modelcontextprotocol.io) server (Spring AI, Streamable HTTP) at **`/mcp`**. Any MCP-capable agent, such as Claude Code, Claude Desktop, Cursor or VS Code, can query the data directly. All tools are read-only: none of them trigger refreshes, Awtrix pushes or history writes.

| Tool | Description |
|---|---|
| `get_current_astronomical_data` | Full live snapshot (moon, planets, probes, light times, Earth, daylight, LEO, aurora, people in space). |
| `get_moon_phase` | Just the moon: phase, illumination, age, days to full moon, distance. |
| `get_astronomical_data_for_date` | Calculated snapshot for an ISO date `yyyy-MM-dd` from `1900-01-01` through `2100-12-31` (at 12:00 UTC). The tool schema publishes `format: date` and that range. Live-only LEO/aurora/crew values are 0 or -1. |
| `list_history_metrics` | Valid metric names, and whether history is enabled. |
| `get_sky_events` | The next meteor shower peaks (with Moon brightness) and solar/lunar eclipses to 2030. `count` is 1–40 (default 8). |
| `get_metric_history` | Stored values for one metric (needs `APP_HISTORY_ENABLED=true`). `metric` is an enum of the history metrics; `limit` is 1–500 (default 60). |
| `get_service_status` | Whether data is available and when it was last updated. |

Set `MCP_API_KEY` to require `Authorization: Bearer <key>` on `/mcp` (strongly recommended when the app is reachable from the internet). Without a key the endpoint is open, like the rest of the API. Set `MCP_ENABLED=false` to turn the server off.

Connect Claude Code:

```bash
claude mcp add --transport http moonphase https://your-host/mcp --header "Authorization: Bearer $MCP_API_KEY"
```

Generic client config (Claude Desktop, Cursor, VS Code, etc.):

```json
{
  "mcpServers": {
    "moonphase": {
      "type": "http",
      "url": "https://your-host/mcp",
      "headers": { "Authorization": "Bearer <MCP_API_KEY>" }
    }
  }
}
```

---

## Configuration

All configuration is via environment variables (or `application.properties`):

| Variable | Default | Description |
|---|---|---|
| `AWTRIXHOSTNAME` | `http://moonclock.local` | Base URL of the Awtrix device |
| `LATITUDE` | `51.4769` | Latitude in decimal degrees (positive = North). Invalid values fall back to Greenwich. |
| `LONGITUDE` | `0.0` | Longitude in decimal degrees (positive = East). Invalid values fall back to 0.0. |
| `CRON_SCHEDULE` | `0 0 0 * * *` | Spring cron expression for the update schedule, evaluated in UTC (default: daily at 00:00 UTC) |
| `SERVER_PORT` | `8080` (local) / `8081` (Docker) | Port the web dashboard listens on |
| `SPRING_MAIN_WEB-APPLICATION-TYPE` | `servlet` | Set to `none` to disable the web dashboard |
| `APP_HISTORY_ENABLED` | `false` | Set to `true` to enable MongoDB history storage |
| `APP_HISTORY_RETENTION_DAYS` | `0` | Days of history to retain (0 = keep all). Older snapshots are purged nightly at 03:00 UTC. |
| `FEEDS_ENABLED` | `true` | NOAA space-weather strip (`GET /api/space-weather`, `GET /api/aurora/oval`), solar activity (`GET /api/solar-activity`), upcoming launches (`GET /api/launches`), close approaches (`GET /api/asteroids`), and bright comets (`GET /api/comets`). In memory only, so it works with history turned off. Set `false` to remove the routes. |
| `FEEDS_SPACE_WEATHER_TTL` / `FEEDS_SPACE_WEATHER_STALE` | `10m` / `6h` | How long the Kp, G-scale and solar-wind feed stays fresh, and how long a failed refresh may keep serving the previous payload. |
| `FEEDS_AURORA_OVAL_TTL` / `FEEDS_AURORA_OVAL_STALE` | `30m` / `6h` | Same, for the downsampled Ovation aurora oval. |
| `FEEDS_LAUNCHES_TTL` / `FEEDS_LAUNCHES_STALE` | `30m` / `6h` | Same, for upcoming launches (`GET /api/launches`, Launch Library 2). One upstream call per refresh, so a healthy cache stays at two calls an hour. A `429` holds further calls until the throttle window opens; the previous list is served in the meantime. |
| `FEEDS_SOLAR_XRAY_TTL` / `FEEDS_SOLAR_XRAY_STALE` | `10m` / `6h` | GOES X-ray flare class and the 24-hour sparkline on `GET /api/solar-activity`. |
| `FEEDS_SOLAR_SUNSPOT_TTL` / `FEEDS_SOLAR_SUNSPOT_STALE` | `12h` / `48h` | Monthly sunspot number from NOAA's observed solar-cycle file. |
| `FEEDS_SOLAR_CME_TTL` / `FEEDS_SOLAR_CME_STALE` | `3h` / `24h` | NASA DONKI CME lookup. Used only when `NASA_API_KEY` is set. |
| `NASA_API_KEY` | _(none)_ | Optional key for DONKI CMEs on the solar activity card. Set it in the environment on the NAS; never commit it. Blank skips DONKI (no outbound call, no CME note) while the X-ray class and sunspot number still load. The key is not sent to the browser, and it is masked in logs. |
| `FEEDS_ASTEROIDS_TTL` / `FEEDS_ASTEROIDS_STALE` | `12h` / `48h` | Same, for near-Earth close approaches (`GET /api/asteroids?max=8`, NASA/JPL CNEOS). `max` is clamped to 1–20. Distances are lunar distances from the current orbit solution. |
| `FEEDS_COMETS_TTL` / `FEEDS_COMETS_STALE` | `6h` / `48h` | Same, for bright comets (`GET /api/comets`, COBS). The request is not gzip-encoded; a gzip body is inflated on the server. |
| `FEEDS_COMETS_MAX_MAG` | `10.0` | Active comets fainter than this estimated brightness are left off `GET /api/comets` (`app.feeds.comets.max-mag`). |
| `SPRING_DATA_MONGODB_URI` | _(none)_ | MongoDB connection URI, e.g. `mongodb://localhost:27017/moonphase` |
| `MCP_ENABLED` | `true` | Set to `false` to disable the MCP server at `/mcp` |
| `MCP_API_KEY` | _(none)_ | When set, `/mcp` requires `Authorization: Bearer <key>` |
| `GRAFANA_LOKI_URL` / `GRAFANA_LOKI_USER` / `GRAFANA_LOKI_API_KEY` | _(none)_ | Grafana Cloud Loki URL, user ID and `logs:write` token for [visitor analytics](#visitor-analytics). Without all three, visits are only logged. |
| `APP_VISITS_ENABLED` | `true` | Set `false` to record no visits at all. |
| `ADMIN_API_KEY` | _(none)_ | The admin key for the menu's **Advanced** actions (`POST /api/refresh`, `POST /api/history/populate`, `DELETE /api/history`, which need `Authorization: Bearer <key>`). Only a salted PBKDF2 hash of the key is kept, in the MongoDB collection `admin_keys`: set the variable once, start the app so it stores the hash, then remove it. Without MongoDB the variable must stay set. With no key set up, the Advanced actions are refused. At start-up the log shows the key's length and fingerprint (`ADMIN_API_KEY received: 36 characters, fingerprint …`); check it is the key you meant with `printf %s '<key>' \| sha256sum \| cut -c1-8`. |
| `APP_RATE_LIMIT_ENABLED` | `true` | Set to `false` to turn off the in-app per-client limit on `/api` and `/mcp`. |
| `APP_RATE_LIMIT_API_CAPACITY` | `120` | Requests allowed per client per window on `/api/**`. A dashboard page is a handful of calls (data, one SSE connection, sky events, history); sky events refresh every 6 hours. |
| `APP_RATE_LIMIT_API_WINDOW_SECONDS` | `60` | Window length for the `/api` limit. Over the limit the response is `429` with `Retry-After`. |
| `APP_RATE_LIMIT_MCP_CAPACITY` | `60` | Requests allowed per client per window on `/mcp`. Counted separately from `/api`. |
| `APP_RATE_LIMIT_MCP_WINDOW_SECONDS` | `60` | Window length for the `/mcp` limit. |

The rate-limit client key is the `Authorization: Bearer` token when one is sent (stored only as a hash), otherwise the `CF-Connecting-IP` header, otherwise the socket address. Static files and `/actuator` are not counted.

When history is enabled, startup creates a unique index on `snapshots.timestamp`. If duplicate timestamps are already stored, the extra documents are removed (the first `_id` in each group is kept) and the failure is logged instead of stopping the app. A moderate collection validator requires `timestamp` to be a BSON date on new writes.

---

## Running with Docker

The recommended way to run Orbitly is via Docker. Create an `env` file (do not commit to version control):

```
AWTRIXHOSTNAME=http://your-awtrix-device.local
LATITUDE=53.4808
LONGITUDE=-2.2426
```

Then start the container:

```bash
docker compose up -d
```

The included `docker-compose.yml` starts both the application and a MongoDB container. MongoDB is exposed on port **27017** so you can connect with [MongoDB Compass](https://www.mongodb.com/products/compass) or any other client using:

```
mongodb://<host-ip>:27017
```

The historical data is stored in the `moonphase` database, `snapshots` collection.

To change the dashboard port, edit `SERVER_PORT` in `docker-compose.yml`:

```yaml
- SERVER_PORT=9090
```

### Exposing the dashboard with a Cloudflare Tunnel

`docker-compose.nas.yml` includes an optional `cloudflared` container that publishes the dashboard on your own domain over HTTPS, with no router port forwarding and no certificates to manage.

1. In the Cloudflare dashboard, go to **Zero Trust → Networks → Tunnels**, create a **Cloudflared** tunnel and copy the token from the install command.
2. Under the tunnel's **Public Hostname** tab, add a hostname (e.g. `orbitly.example.com`) with service type **HTTP** and URL `moonphase-app:8081`.
3. In `.env` next to the compose file, set:

   ```
   CLOUDFLARE_TUNNEL_TOKEN=<token>
   COMPOSE_PROFILES=tunnel
   MCP_API_KEY=<openssl rand -hex 32>
   ADMIN_API_KEY=<openssl rand -hex 32>
   ```

4. Start the stack: `docker compose -f docker-compose.nas.yml up -d`.

The dashboard sends an SSE keepalive every 30 seconds, so live updates survive Cloudflare's 100-second idle timeout. Set `MCP_API_KEY` and `ADMIN_API_KEY` before going public, or put the hostname behind a Cloudflare Access policy.

Or pull the latest image directly from Docker Hub:

```bash
docker pull jamieharwood/moonphase:latest
```

---

## Building

```bash
./gradlew bootJar
```

Or build the Docker image:

```bash
docker build -t jamieharwood/moonphase:latest .
```

---

## Awtrix Apps

The following named apps are pushed to the Awtrix device on every scheduled or manual run:

| App Name | Content | Icon |
|---|---|---|
| `moonphase` | Current phase name | Phase icon |
| `moonillumination` | Illumination % | Phase icon |
| `fullmoon` | Days until next full moon | `FullMoon` |
| `marsDistanceAu` | Earth–Mars distance in AU | `MARS` |
| `jupiterDistanceAu` | Earth–Jupiter distance in AU | `JUPITER` |
| `saturnDistanceAu` | Earth–Saturn distance in AU | `SATURN` |
| `voyager1` | Voyager 1 distance in AU | `VOYAGER` |
| `voyager2` | Voyager 2 distance in AU | `VOYAGER` |
| `newhorizons` | New Horizons distance in AU | `NEWHORIZONS` |
| `summersolstice` | Days until summer solstice | `SUMMER` |
| `wintersolstice` | Days until winter solstice | `WINTER` |
| `CurrentDayLength` | Current daylight hours | `DAYLENGTH` |
| `earthSpeed` | Earth orbital speed in km/s | `EARTH` |
| `moonDistance` | Moon distance in km | `MOON` |
| `perihelion` | Days until perihelion | `PERIHELION` |
| `aphelion` | Days until aphelion | `PERIHELION` |
| `lightMars` | Light travel time to Mars | `LIGHT` |
| `lightJupiter` | Light travel time to Jupiter | `LIGHT` |
| `auroraKp` | Current Kp index (`⚡Kp5.0` during storms) | `AURORA` |
