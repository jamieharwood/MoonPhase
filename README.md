# Orbitly

Orbitly calculates moon phases, planetary distances, light-travel times, and the dates of solstices, perihelion, and aphelion. A schedule pushes those figures to an [Awtrix](https://awtrixdocs.blueforcer.de/) clock and serves an almost live dashboard in the browser. No account is required.

The source repository is [MoonPhase](https://github.com/jamieharwood/MoonPhase). The Docker image is `jamieharwood/moonphase:latest`. The Spring application name is Orbitly. <!-- // pragma: allowlist secret -->

**Open the dashboard:** [getorbitly.app](https://getorbitly.app)

**Support Orbitly:** [GitHub Sponsors](https://github.com/sponsors/jamieharwood) · [Ko-fi](https://ko-fi.com/F1F24JHIW) <!-- // pragma: allowlist secret -->

## Calculations

The schedule defaults to once a day at 00:00 UTC (`CRON_SCHEDULE`). Startup and a manual refresh publish the current snapshot to the dashboard. Only the scheduled run writes history.

### Moon

Phase name, age, illumination, Earth–Moon distance, and the next new and full moon, from Paul Schlyter's lunar elements. The logs include an ASCII moon. Awtrix receives the phase name, illumination, and days until full moon. On the dashboard, a full moon inside the perigee band is badged **supermoon**; other close and far distances are badged **perigee** or **apogee** (about 370,400 km and 404,000 km).

### Solar system and light travel

Heliocentric distances for Mercury through Pluto, and Earth–Mars, Earth–Jupiter, and Earth–Saturn. Light-travel time from the Sun to each of those bodies and to Voyager 1 and Voyager 2. Logs compare the year's minimum and maximum for the Sun, Mars, Jupiter, Saturn, and the Moon.

### Deep space

- **Voyager 1 & 2** and **New Horizons** — distance from Earth, integrated from JPL Horizons state vectors under the Sun's gravity.
- **James Webb Space Telescope** — distance from Earth in km, read from JPL Horizons on each refresh. Past dates store −1.

### Earth

Orbital speed (km/s and km/h) from the vis-viva equation, axial tilt from the IAU obliquity formula, and daylight hours at the configured latitude. Sunrise and sunset on the Earth card are UTC clock times for the server's `LATITUDE` and `LONGITUDE` (default 51.4769° N, 0.0° E). The snapshot also stores a Kp index from NOAA SWPC.

### Near Earth

On each refresh, altitudes and constellation counts come from the [TLE API](https://tle.ivanstanojevic.me/): ISS, Tiangong (Tianhe), Hubble, active Starlink and Amazon Kuiper entries, and the catalogue total when the API provides it. People in space come from the [open people-in-space list](https://github.com/corquaid/international-space-station-APIs). Past dates store zeros for these fields and −1 for Kp.

### Upcoming orbital events

Days until the next summer solstice, winter solstice, perihelion, and aphelion.

## Accuracy

`EphemerisAccuracyTest` checks the ephemeris against [JPL Horizons](https://ssd.jpl.nasa.gov/horizons/):

| Quantity | Method | Typical error vs Horizons |
|---|---|---|
| Planet distances (Sun and Earth) | JPL Keplerian element tables, full 3-D Kepler solution | ≤ 0.03 AU (≤ 0.2 %) |
| Moon distance | Lunar orbit plus principal perturbations | ≤ ~600 km |
| Moon illumination / phase | True Sun–Moon elongation | < 0.1 %; new/full moon within minutes |
| Voyager 1 & 2, New Horizons | Two-body integration from Horizons state vectors (2026) | ≤ 0.02 AU, 2020–2035 |
| James Webb | JPL Horizons query on each refresh | the Horizons range from that query; −1 for past dates |

For Mars, Jupiter, and Saturn, `*DistanceAu` is Earth→planet (history and Awtrix) and `*HelioDistanceAu` is Sun→planet (the dashboard and light times).

## Web dashboard

The dashboard is on by default at `http://localhost:8080/` (port 8081 in Docker). The public copy is [https://getorbitly.app](https://getorbitly.app). The page subtitle is "Astronomical dashboard, almost live": the snapshot arrives over Server-Sent Events when a calculation finishes, and the feed cards refresh on their own schedules.

![Orbitly Dashboard](dashboard.png)

An optional location (Settings → Location) is stored only in this browser's `localStorage` (`orbitly.location`) and is never sent to the Orbitly server. No account is required. Tonight, overhead passes, the aurora-chance line, and meteor radiant altitude use that place on the device. Cloud cover, when a shower peak is within three days, is requested by the browser from Open-Meteo; the coordinates, rounded to 0.1°, go only there.

### Settings

The sticky header is the **☰ Menu**. A choice applies immediately and leaves the panel open; an action, a click outside, or Escape closes it. Choices are saved in `localStorage`.

| Setting | Description |
|---|---|
| **Theme** | Classic, Light, Monochrome, Mission Blue, Sky, Neon, Daylight, Indigo, Copper, Gold — the same palettes as the Orbitly apps. A theme saved under an earlier name carries over. |
| **Night mode** | Red on black for stargazing. It replaces the theme while it is on, including the animated moon, flybys, emoji, and the chart. |
| **Distance units** | AU / km / mi for solar-system and deep-space distances. Near-Earth values stay in km, or switch to miles. |
| **Language** | English, German, Spanish, French, or Portuguese. Defaults to the browser language. Strings are shared with the Orbitly Android app. |
| **Location** | Optional. "Use my location", or type a latitude and longitude, then Save. Clear removes it. Used only for the on-device sky features above. |
| **Flybys** | **Planets** (rocket trips, including tours and the catch tower), **Satellites** (ISS, Tiangong, Hubble, Starlink, and Kuiper), and **Sky events** (meteors and eclipses on their days). All on by default. |
| **Dashboard layout** | Every card with move up / move down and show / hide. **Reset layout** restores the default order and shows everything. Saved only on this device. |
| **Notifications** | Geomagnetic storms (NOAA G1 and above), full moons, meteor shower peaks, and bright satellite passes. Once allowed, **Meteor shower peaks** and **Satellite passes** can each be switched off. See [Browser notifications](#browser-notifications). |
| **⇩ Install App** | Installs the PWA where the browser offers it. |
| **Support / Sponsor / Feedback** | [Ko-fi](https://ko-fi.com/F1F24JHIW), [GitHub Sponsors](https://github.com/sponsors/jamieharwood), and an email to feedback@greenlarma.com. | <!-- // pragma: allowlist secret -->
| **🔒 Advanced** | **↻ Refresh**, **Populate Past**, and **Reset Data**, behind the admin key (`ADMIN_API_KEY`). The browser remembers the key until **Lock** or until the server refuses it. |

### Card controls

Every card has **Maximize** and **Data source**. Maximize fills the page (Restore, or Escape, puts it back). Data source opens a popup for that card. Feed cards also show the attribution string from the API once the response has arrived. The sources are listed under [Data sources](#data-sources).

**Card links.** Maximizing a card puts its name in the address bar, so the link opens that card maximized: for example `https://getorbitly.app/#tides`. Restoring it (or Escape) removes the name again, and neither adds a Back step. The names are the card ids without `card-` (`moon`, `tides`, `tonight`, `solar`, `earth`, `solar-activity`, `near`, `deep`, `events`, `sky`, `radiant`, `launches`, `asteroids`, `comets`, `history`), plus `overhead` and `space-weather`. A feed card that is still empty is opened when it fills, within 30 seconds. A card hidden in Dashboard layout stays hidden.

Drag a card by its handle to move it; the order, and any cards hidden under Settings → Dashboard layout, stay in this browser only. Cards added in a later release appear at the end.

**Tour** in the header (or the `T` key) starts a guided tour: each visible card is maximized in turn with a caption from what it is showing. `→` skips ahead, and Escape or **Exit** puts the dashboard back as it was. The time per card (10–20 s) and whether it loops are remembered.

### Cards

#### Moon Phase

Illumination, phase name, a lunar-cycle bar ("Day N of 29.5"), the eight phases with today highlighted, the next new and full moon, Earth–Moon distance, and the next moonrise and moonset for the server's latitude and longitude, shown on this device's clock. **ASCII / Animated** is remembered in the browser.

- **ASCII** — the server-generated art for the current phase.
- **Animated** (default) — a canvas moon whose terminator follows the snapshot, then keeps moving until the next one. A moon base and a landing rocket sit on the surface. Star colours follow the theme.
  - **Outings** — about once a minute the rocket leaves the landing loop: a tour of the page, the catch tower, Mars with a landing, another planet or Pluto, or James Webb, Voyager 1, Voyager 2, or New Horizons.
  - **Near-Earth passes** — ISS, Tiangong, Hubble, or a Starlink or Amazon Kuiper train.
  - **Sky calendar** — meteors for two nights either side of a shower peak; the Earth's shadow on a lunar eclipse; the Sun behind the Moon on a solar eclipse.
  - Drawn on `#flight-layer`, which does not take clicks, and switched off when the system asks for reduced motion. From the console: `orbitlyDemo.outing('saturn')`, `orbitlyDemo.pass('starlink')`, `orbitlyDemo.day('2027-08-02')`, `orbitlyDemo.state()`.

#### Earth–Moon Tides

The equilibrium tide for the current lunar month from `GET /api/tides`: Earth, Moon and the two tidal bulges, a tidal index (1 = the Moon at its mean distance), lunar distance, phase, and the next spring and neap tides. **Play** and the scrubber move through the month. With a saved location the card adds the equilibrium high and low times for that place at the scrubbed instant; times follow longitude, and latitude only scales the range. It is the open-ocean astronomical tide, not a coastal tide table.

#### Tonight

Planets for the night ahead, calculated in the browser with the vendored [astronomy-engine](https://github.com/cosinekitty/astronomy) (2.1.19). Mercury through Saturn are listed; **More** opens Uranus and Neptune. With a saved location the card adds altitude and moonrise and moonset for that place. Times follow the device clock, and a note appears when the saved longitude sits in another zone. The Sun's altitude is only the darkness check inside the calculation. A timeline shows altitude through the dark window, with meteor showers, eclipses, and (when the Overhead card has them) satellite passes.

#### Solar System in Motion

Mercury through Pluto: distance from the Sun, and light-travel time, in the selected units. Above the list, an angled orrery from the same JPL Keplerian elements: drag to rotate, scroll or pinch to zoom, switch between angled and top-down, inner planets or the whole system, and play or scrub the date at a day, week, or month per second. Selecting a planet shows its period, speed, distance from the Sun and Earth, constellation, and — with a saved location — whether it is in the evening, morning, or dark sky.

#### Earth

| Row | Description |
|---|---|
| Orbital speed | km/s, and the same speed in km/h |
| Daylight hours | At the server's configured latitude |
| Sunrise (UTC~) / Sunset (UTC~) | UTC clock times for the server's latitude and longitude |
| Axial tilt | Degrees |

#### Aurora & space weather, and Solar activity

Side by side under Earth; stacked on a narrow screen. Both stay out of the snapshot.

| Panel | What it shows |
|---|---|
| Aurora & space weather | Latest Kp and its label, three-hour observed and forecast bars, the G-scale outlook, solar-wind Bz, speed, and density, and — with a saved location — aurora probability from the OVATION oval. `GET /api/space-weather`, `GET /api/aurora/oval`. |
| Solar activity | GOES primary long-band (0.1–0.8 nm) flare class, A–X badge, 24-hour peak, and a 5-minute log-scale sparkline; the latest SWPC sunspot number; an Earth-directed CME arrival pill when NASA DONKI reports one that has not arrived. `GET /api/solar-activity`. With `NASA_API_KEY` unset, the flare class and sunspot number still show and DONKI is not called. |

#### Upcoming events

Summer solstice, winter solstice, perihelion, and aphelion, soonest first.

#### Meteor showers & eclipses

The next sky events from `GET /api/sky-events` (default 8, `count` up to 40, optional `from`). The twelve major showers carry peak rate and moonlight; solar and lunar eclipses run through 2030.

The shower panel adds a countdown, a dark-skies tag from the moonlight (dark at or below 25% lit, some through 60%, bright above that), the radiant constellation, and — with a saved location — radiant altitude from astronomy-engine. Within three days of the peak the browser asks [Open-Meteo](https://open-meteo.com/) for cloud cover and shows go / maybe / no-go.

#### Radiant sky

Annual meteor showers from `GET /api/meteor-showers`: active, peaking, peaking soon, or upcoming, with the window, zenithal hourly rate, entry speed, parent body, and a moonlight rating (excellent, good, fair, poor). A sketch of the selected radiant among bright guide stars has streaks that follow the peak rate, not a count of meteors overhead. With a saved location the radiant becomes a compass bearing, and on a phone the dial follows the phone as it turns. Attribution: "Shower parameters by the IMO and the IAU Meteor Data Center. Moonlight by Orbitly."

#### Near Earth

Altitudes in km or miles, never AU.

| Section | Rows |
|---|---|
| Stations & telescopes | ISS, Tiangong, Hubble |
| Constellations | Starlink, Amazon Kuiper, and total catalogued objects when the TLE API provides it |
| People in space | Per spacecraft, with the total in the header. Craft docked to the ISS are marked **★**. A footnote gives the ISS crew count. |
| Next crewed flight | A chip from Launch Library 2 when a crewed launch is in the cached list |

A draggable Earth above the table shows the orbits: ISS, Tiangong and Hubble from their latest elements once the Overhead feed has loaded them, and the Starlink and Kuiper shells at a typical altitude and inclination. The picture spreads the altitudes out so low Earth orbit is readable; the readout stays in km.

#### Overhead

Ground tracks of ISS (25544), Tiangong / Tianhe (48274), and Hubble (20580), drawn in the browser with vendored [satellite.js](https://github.com/shashwatak/satellite-js) (6.0.1) and a [Natural Earth](https://www.naturalearthdata.com/) 1:110m land outline. Elements come from `GET /api/satellites/elements` (CelesTrak OMM, TLE API if CelesTrak cannot be reached). The card says positions are calculated from the latest elements. Passes above 10° in the next 48 hours need a saved location; the list is hidden until then. The card itself stays hidden until elements arrive. A zenith compass (north up, rings at 30° and 60°) places the passing satellites, the planets and the Moon for the saved place, and any shower radiant within two days of its peak; selecting one draws its bearing.

#### Deep space

James Webb (L2) in km or miles. Voyager 1, Voyager 2, and New Horizons in the selected units.

#### Upcoming launches

`GET /api/launches` (Launch Library 2, The Space Devs). Hidden until the feed has something to show. Attribution: "Launch data by The Space Devs".

#### Close approaches

`GET /api/asteroids` (NASA/JPL CNEOS). Up to five approaches still ahead, distances in lunar distances from the current orbit solution, with a size range when the feed has one. A draggable Earth–Moon view flies each object past at its published miss distance, cycling through the list; click a row to hold on that one. The flyby is a schematic, not the real trajectory. Hidden when nothing is still ahead. Attribution: "Close-approach data by NASA/JPL CNEOS".

#### Bright comets

`GET /api/comets` (COBS). Up to five comets whose next peak or perihelion is still ahead and at or brighter than `FEEDS_COMETS_MAX_MAG` (default 10), soonest first. The magnitude is the fainter of COBS's figure for that return and an estimate from the published orbit that stays at least 20° from the Sun, so a coronagraph peak is not listed as a visual comet. Hidden when none qualify. Attribution: "Comet observations by COBS".

#### Historical data

Requires MongoDB. Otherwise the card is hidden.

- **Metric** — every graphable field (table below).
- **Range** — 7 / 14 / 30 / 90 / 365 days, 2 / 5 years, or the newest 10,000 points.
- **Graph** — Timeline, or Monthly by year (one bar per year for each month, newest 8 years, dashed average over complete months). Daylight is a monthly total; other metrics are monthly averages. Type, metric, and range are remembered.
- **↓ CSV** — the metric and range on screen.

Chart.js draws the timeline. The chart follows the next SSE update.

### Manual refresh

**↻ Refresh** under Advanced recalculates the current snapshot and pushes Awtrix. It does not write history. The spinner stays up until the SSE update arrives. A second refresh while one is running returns `429`.

### History

One point per scheduled run (00:00 UTC). Startup and manual refresh update the dashboard only. **Populate Past** backfills extra days on purpose.

| Category | Metrics |
|---|---|
| Moon | Illumination (%), age (days), distance (km), tidal index, days until full moon, daylight hours |
| Solar system | Sun→Earth, Sun→Mercury, Sun→Venus, Earth→Mars, Earth→Jupiter, Earth→Saturn, Sun→Uranus, Sun→Neptune, Sun→Pluto, Sun→Voyager 1, Sun→Voyager 2 (AU) |
| Deep space | Voyager 1, Voyager 2, New Horizons (AU) |
| Earth | Orbital speed (km/s and km/h), axial tilt (°), Kp |
| Near Earth | ISS, Tiangong, and Hubble altitudes (km); Starlink, Kuiper, and total counts; ISS crew; people in space |
| Events | Days until summer solstice, winter solstice, perihelion, aphelion |

`APP_HISTORY_RETENTION_DAYS` (0 = keep all) deletes older snapshots nightly at 03:00 UTC.

**Populate Past** asks for a number of days (`1`–`80000`, default 30). Days that would fall before 1900-01-01 are trimmed to that date. LEO fields in a backfill are 0; Kp is −1; James Webb is −1.

The tidal index (the Earth–Moon Tides card's equilibrium value) depends only on the time, so snapshots stored before it was recorded show the value calculated for their timestamp. Its timeline shows the spring–neap fortnight, with higher spring peaks near perigee.

### Browser notifications

The switch appears where the browser supports the Notifications API (a secure origin). Notifications cover only:

- **Geomagnetic storms** at NOAA G1 and above (the G-scale, or Kp ≥ 5 on a 3-hour bin that has not ended), read from `GET /api/space-weather`. The storm window is stored in this browser and is not repeated. If that feed is missing, the snapshot Kp still alerts once per UTC day when it is at least 5.
- **Full moon** tonight (0 days) or tomorrow (1 day), at most every 6 hours while the page is open.
- **Meteor shower peaks** on the peak night of one of the major showers, with the peak rate and how much of the Moon is lit. With a saved location the cloud forecast for that night is added, and a no-go night is not announced. Each shower night is announced once.
- **Satellite passes**: ISS, Tiangong, or Hubble about 15 minutes before a visible pass (sunlit craft, dark sky) that climbs at least 30°, with the rise time, peak height, and direction. Needs a saved location. Each pass is announced once.

Notifications only fire while the dashboard is open in a tab; there is no push service. The meteor and pass alerts are worked out in the browser (`alerts.js`) from what the shower and Overhead cards already calculated, so no location or extra request reaches the Orbitly server. The two switches are saved in this browser.

### Installing as an app

The dashboard is a PWA. Chrome and Edge show **⇩ Install App** in the menu. On iOS and macOS Safari, Share → Add to Home Screen uses the 180×180 icon. The service worker is network-first, and static files are precached. Install needs HTTPS; `localhost` is exempt. In production, put the container behind a reverse proxy (nginx and a certificate, or the Cloudflare tunnel in `docker-compose.nas.yml`).

### Headless mode

```
SPRING_MAIN_WEB-APPLICATION-TYPE=none
```

That starts no web server, so there is no dashboard and no feed routes. The app keeps running and pushes to Awtrix on `CRON_SCHEDULE` (`spring.main.keep-alive=true`). Bash cannot set a name with hyphens directly, so from a shell use `env`:

```bash
env 'SPRING_MAIN_WEB-APPLICATION-TYPE=none' java -jar build/libs/MoonPhase-1.0-SNAPSHOT.jar
```

Docker Compose `environment:` entries take the name as it is.

### Footer

The refresh schedule, the last update time, a Ko-fi badge, a GitHub Sponsors button, and a Snap Store badge for the Orbitly desktop app ([snapcraft.io/orbitly](https://snapcraft.io/orbitly)). The dark badge is used on dark themes; the light badge on Light, Mission Blue, and Daylight.

## Visitor analytics

Each page load or refresh is recorded and, with the settings below, sent to Grafana Cloud Loki. The included dashboard charts it. This is separate from the optional location, which stays in the browser.

### What is recorded

| Field | Example | Notes |
|---|---|---|
| `time` | `2026-12-04T10:15:30Z` | When the server received it (UTC). |
| `event` | `load`, `reload`, `back_forward` | Also a Loki label. |
| `visitor` | `3f9c0a1b7d2e4c58` | Anonymous daily ID: a hash of the IP address and browser with a salt that changes every day and is never stored. No cookies; the same person gets a new ID the next day. |
| `country`, `region`, `city`, `continent`, `timezone` | `GB`, `England`, `London`, `EU`, `Europe/London` | From Cloudflare. `local` for a visit from your own network. |
| `browser`, `os`, `device` | `Chrome`, `Windows`, `desktop` | Parsed from the user agent. The full user agent is not kept. |
| `host` | `getorbitly.app` | The address the page was opened on (lower case, no port, no `www.`). |
| `referrer` | `google.com` | Referring site only. Empty for a direct visit. |
| `language`, `browser_timezone`, `screen`, `viewport` | `en-GB`, `Europe/London`, `1920x1080`, `1280x720` | From the browser. |
| `theme`, `graphic`, `units`, `night`, `installed_app` | `dark`, `animated`, `km`, `false`, `true` | How the dashboard is set. |
| `path` | `/` | |

IP addresses are not sent to Grafana. Bots are dropped. A browser that sends Global Privacy Control is not recorded (Do Not Track is not honoured). The page posts to `/api/hello` because blockers drop analytics-looking paths. Each visit is also logged (`orbitly.visits`).

### Home Assistant

The Orbitly Home Assistant integration polls `GET /api/data` and `GET /api/sky-events` with `User-Agent: OrbitlyHomeAssistant/<version> (+https://getorbitly.app)`. The first poll each UTC day for an install and version is recorded (`source="ha"`): `time`, the same anonymous daily `visitor` id, `version`, and `country` from Cloudflare's `CF-IPCountry` (`local` on the home network, `unknown` when Cloudflare did not send a country). Later polls that day are not shipped, so a 15-minute poll does not fill Loki. The address and the full user agent are not kept.

When the three Loki settings are set, a daily job (04:20 UTC, or `APP_VISITS_HA_ANALYTICS_CRON`) fetches [Home Assistant Analytics](https://analytics.home-assistant.io/custom_integrations.json) and ships one line (`source="hacs"`) with `ha_analytics_active` and the `versions` object for the `orbitly` integration. A missing entry is recorded as `0`. A failed fetch is logged and skipped; the dashboard and the clock keep running. `APP_VISITS_ENABLED=false` turns web visits and both Home Assistant records off.

### Setting it up

1. **Grafana Cloud.** Loki → Details: the URL and the user number, plus an access-policy token with `logs:write`.
   ```
   GRAFANA_LOKI_URL=https://logs-prod-012.grafana.net
   GRAFANA_LOKI_USER=123456
   GRAFANA_LOKI_API_KEY=glc_…
   ```
   Visits are pushed every 10 seconds. If Grafana is unreachable they wait in memory (up to 10,000). Without all three settings, visits are only logged.
2. **Cloudflare location headers.** Visitors reach the site through Cloudflare (the tunnel in `docker-compose.nas.yml`, or a proxied DNS record). For city, region, and time zone, turn on **Rules → Transform Rules → Managed Transforms → Add visitor location headers**.
3. **The dashboard.** Grafana → Dashboards → New → Import, upload [`grafana/orbitly-visitors-dashboard.json`](grafana/orbitly-visitors-dashboard.json), and pick the Grafana Cloud Logs data source. It charts visits, refreshes, unique visitors, countries, cities, referrers, which site (`host`) was used, browsers, systems, devices, languages, themes, installed-app use, the latest visits, daily active Home Assistant installs, their versions and countries, and the Home Assistant Analytics total. Re-import to pick up the Home Assistant panels. Web charts stay on `source="web"`.

### LogQL

```logql
# Visits per hour
sum(count_over_time({service_name="orbitly", source="web"} [1h]))
# Unique visitors today
count(sum by (visitor) (count_over_time({service_name="orbitly", source="web"} | json visitor [1d])))
# Visits by country and city
sum by (country, city) (count_over_time({service_name="orbitly", source="web"} | json [$__range]))
# Daily active Home Assistant installs
count(sum by (visitor) (count_over_time({service_name="orbitly", source="ha"} | json visitor [1d])))
# Home Assistant installs by country
sum by (country) (count_over_time({service_name="orbitly", source="ha"} | json country | country != "" [$__range]))
# Home Assistant Analytics total
last_over_time({service_name="orbitly", source="hacs"} | json | unwrap ha_analytics_active [1d])
```

Streams are `{service_name="orbitly", source="web"|"ha"|"hacs", event=…}`. Web events are `load`, `reload` and `back_forward`. Home Assistant install sightings use `event="active"`; the Analytics sample uses `event="daily"`.

## REST API

`/api` and `/mcp` are rate-limited per client (bearer token when one is sent, otherwise `CF-Connecting-IP`, otherwise the socket address). Over the limit the response is `429` with `Retry-After`. Static files and `/actuator` are not counted.

`POST /api/refresh`, `POST /api/history/populate`, `DELETE /api/history`, and `POST /api/admin/verify` need `Authorization: Bearer <admin key>`. With no key set up they return 403; a wrong or missing key returns 401. Other reads stay open.

| Method | Endpoint | Description |
|---|---|---|
| `GET` | `/api/data` | Latest `AstronomicalSnapshot` as JSON. `503` if none yet. |
| `GET` | `/api/events` | SSE. An `update` event carries the snapshot when a calculation finishes. A comment every 30 seconds keeps the stream open. |
| `POST` | `/api/refresh` | Recalculate now. `202`, or `429` if one is already running. Admin key. |
| `GET` | `/api/health` | Snapshot, history, and whether a refresh is running. Actuator probes are at `/actuator/health`. |
| `GET` | `/api/sky-events?count=N&from=YYYY-MM-DD` | Next meteor peaks and eclipses (default 8, `count` clamped to 1–40). `from` defaults to today and is clamped to 1900-01-01..2100-12-31. Shower objects include `zhr`, `moonLitPercent`, radiant constellation, right ascension (sidereal hours), declination, and a viewing hint. |
| `GET` | `/api/history?metric=X&limit=N` | Newest N points for metric X, oldest first. `limit` 1–10000, default 60. `400` outside that. `503` when history is off. |
| `GET` | `/api/history/monthly?metric=X` | One value per calendar month (`year`, `month`, `value`, `days`, `daysInMonth`). Daylight is summed; other metrics are averaged. |
| `GET` | `/api/history/export?metric=X&limit=N` | CSV download. `limit` 1–10000; omitted means the newest 10000, which is the cap. |
| `POST` | `/api/history/populate?days=N` | One snapshot per day for the past N days (`1`–`80000`, default 30), trimmed to 1900-01-01, at 12:00 UTC, in batches of 1000. `202`. `400` outside the range, `429` if one is running, `503` if history is off. Repeated runs upsert by timestamp. Admin key. |
| `DELETE` | `/api/history` | Deletes stored snapshots. `204`. Admin key. |
| `GET` | `/api/admin/status` | `{"configured": true\|false}` — whether an admin key is set up. |
| `POST` | `/api/admin/verify` | `204` when the bearer key matches. Admin key. |
| `POST` | `/api/hello` | Records a page view. Always `204`. `POST /api/visit` is the same route. |
| `GET` | `/api/space-weather` | Kp bars, G-scale, solar wind, and the G1+ alert. |
| `GET` | `/api/aurora/oval` | OVATION oval, downsampled. Zero-probability cells are omitted. |
| `GET` | `/api/solar-activity` | GOES X-ray, sunspot number, and a future Earth-directed CME when DONKI is configured. |
| `GET` | `/api/launches?limit=N` | Upcoming launches. `limit` defaults to 8 and is clamped to 1–10. `nextCrewed` is chosen from the full cached list of 10. |
| `GET` | `/api/satellites/elements?ids=` | OMM elements. `ids` defaults to `25544,48274,20580`. Any other catalogue number is `400` and is never fetched. |
| `GET` | `/api/asteroids?max=N` | Close approaches still ahead. `max` defaults to 8 and is clamped to 1–20. |
| `GET` | `/api/meteor-showers?date=YYYY-MM-DD` | Annual showers with status, window, ZHR, radiant, guide stars, and moonlight rating. Calculated on the server, no feed or key. `date` defaults to today (UTC) and is clamped to 1900-01-01..2100-12-31. Same envelope as the feeds below. |
| `GET` | `/api/tides` | Equilibrium tide over the current synodic month: tidal index samples, lunar distance, phase, and spring and neap dates. Plain JSON, cached for 10 minutes. |
| `GET` | `/api/comets` | Upcoming comets at or brighter than `FEEDS_COMETS_MAX_MAG`, soonest first, at most 5. |

Feed routes exist only when `FEEDS_ENABLED` is true (the default) and the app is serving the web UI. Each success is:

```json
{
  "data": {},
  "fetchedAt": "2026-12-12T17:00:00Z",
  "stale": false,
  "attribution": "Space weather data by NOAA SWPC"
}
```

`503` with `Cache-Control: no-store` when a feed has nothing to serve. A success may be cached by the browser for half the feed's fresh TTL. Attribution strings:

| Route | Attribution |
|---|---|
| `/api/space-weather`, `/api/aurora/oval` | Space weather data by NOAA SWPC |
| `/api/solar-activity` | Solar data by NOAA SWPC, or NOAA SWPC & NASA DONKI when a NASA key is set |
| `/api/launches` | Launch data by The Space Devs |
| `/api/satellites/elements` | Orbital elements by CelesTrak |
| `/api/asteroids` | Close-approach data by NASA/JPL CNEOS |
| `/api/comets` | Comet observations by COBS |
| `/api/meteor-showers` | Shower parameters by the IMO and the IAU Meteor Data Center. Moonlight by Orbitly. |

### Health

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

Before the first snapshot, `status` is `STARTING`, `dataAvailable` is false, and `snapshot` is `WAITING`. History is `DISABLED` when MongoDB is off.

## MCP server

A [Model Context Protocol](https://modelcontextprotocol.io) server (Spring AI, Streamable HTTP) is at **`/mcp`**. The tools are read-only: they do not refresh, push Awtrix, or write history. Feed routes are not MCP tools.

| Tool | Description |
|---|---|
| `get_current_astronomical_data` | Latest snapshot: moon, planets, probes, light times, Earth, daylight, UTC sunrise and sunset, near Earth, Kp, people in space. |
| `get_moon_phase` | Phase, illumination, age, days to full moon, distance. |
| `get_astronomical_data_for_date` | Snapshot for `yyyy-MM-dd` from 1900-01-01 through 2100-12-31, at 12:00 UTC. The schema publishes `format: date` and that range. Near-Earth, Kp, crew, and James Webb are 0 or −1. |
| `get_sky_events` | Next shower peaks and eclipses to 2030. `count` is 1–40 (default 8). |
| `get_meteor_showers` | The annual showers as seen from `date` (optional, default today UTC): status, window, peak, ZHR, speed, parent body, radiant, and moonlight rating for that night and the peak. The same calculation as `/api/meteor-showers`, without the guide stars. |
| `get_tides` | Equilibrium tide now, or at 12:00 UTC on `date`: tidal index, spring / neap / moderate, lunar distance and perigee or apogee, phase, the next spring and neap, and the month's curve at about one point a day. With both `latitude` (−90–90) and `longitude` (−180–180), adds the equilibrium high and low waters for that place on that UTC day. The coordinates are used for the calculation only and are not stored. Not a coastal tide table. |
| `list_history_metrics` | Metric names, and whether history is enabled. |
| `get_metric_history` | Stored values for one metric (`APP_HISTORY_ENABLED=true`). `metric` is an enum of the history metrics; `limit` is 1–500 (default 60). |
| `get_service_status` | Whether a snapshot exists, and when it was updated. |

Set `MCP_API_KEY` so `/mcp` requires `Authorization: Bearer <key>`. Without a key the endpoint is open. `MCP_ENABLED=false` turns the server off.

```bash
claude mcp add --transport http moonphase https://your-host/mcp --header "Authorization: Bearer $MCP_API_KEY"
```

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

## Configuration

Environment variables override `application.properties`.

| Variable | Default | Description |
|---|---|---|
| `AWTRIXHOSTNAME` | `http://moonclock.local` | Awtrix base URL |
| `LATITUDE` | `51.4769` | Decimal degrees, north positive. Invalid values fall back to Greenwich. Used for daylight and for UTC sunrise and sunset. |
| `LONGITUDE` | `0.0` | Decimal degrees, east positive. Invalid values fall back to 0. |
| `CRON_SCHEDULE` | `0 0 0 * * *` | Spring cron, evaluated in UTC |
| `SERVER_PORT` | `8080` (local) / `8081` (Docker) | Dashboard port |
| `SPRING_MAIN_WEB-APPLICATION-TYPE` | `servlet` | `none` disables the web server |
| `APP_HISTORY_ENABLED` | `false` | `true` plus a MongoDB URI stores history |
| `APP_HISTORY_RETENTION_DAYS` | `0` | Days to keep (0 = all). Older snapshots are purged at 03:00 UTC. |
| `SPRING_DATA_MONGODB_URI` | _(none)_ | e.g. `mongodb://localhost:27017/moonphase` |
| `FEEDS_ENABLED` | `true` | In-memory feeds: space weather, aurora oval, solar activity, launches, station elements, close approaches, and comets. `false` removes those routes. History can stay off. |
| `FEEDS_SPACE_WEATHER_TTL` / `FEEDS_SPACE_WEATHER_STALE` | `10m` / `6h` | Fresh TTL and stale-if-error window for `/api/space-weather` |
| `FEEDS_AURORA_OVAL_TTL` / `FEEDS_AURORA_OVAL_STALE` | `30m` / `6h` | Same, for `/api/aurora/oval` |
| `FEEDS_LAUNCHES_TTL` / `FEEDS_LAUNCHES_STALE` | `30m` / `6h` | Launch Library 2. One upstream call per refresh. A `429` holds further calls until the throttle window opens; the previous list is served in the meantime. |
| `FEEDS_SOLAR_XRAY_TTL` / `FEEDS_SOLAR_XRAY_STALE` | `10m` / `6h` | GOES X-ray on `/api/solar-activity` |
| `FEEDS_SOLAR_SUNSPOT_TTL` / `FEEDS_SOLAR_SUNSPOT_STALE` | `12h` / `48h` | Monthly sunspot number |
| `FEEDS_SOLAR_CME_TTL` / `FEEDS_SOLAR_CME_STALE` | `3h` / `24h` | NASA DONKI CME lookup. Used only when `NASA_API_KEY` is set. |
| `NASA_API_KEY` | _(none)_ | Optional. Enables the Earth-directed CME arrival pill on the solar activity card. Blank skips DONKI (no outbound call) while X-ray and sunspots still load. The key is not sent to the browser and is masked in logs. Do not commit it. |
| `FEEDS_SATELLITE_ELEMENTS_TTL` / `FEEDS_SATELLITE_ELEMENTS_STALE` | `2h` / `24h` | `/api/satellites/elements`. 2 h matches CelesTrak's one-pull rule. |
| `FEEDS_ASTEROIDS_TTL` / `FEEDS_ASTEROIDS_STALE` | `12h` / `48h` | `/api/asteroids` |
| `FEEDS_COMETS_TTL` / `FEEDS_COMETS_STALE` | `6h` / `48h` | `/api/comets`. The request is not gzip-encoded; a gzip body is inflated on the server. |
| `FEEDS_COMETS_MAX_MAG` | `10.0` | Brightness cut-off for `/api/comets` (`app.feeds.comets.max-mag`). An upcoming return fainter than this is left off the card. |
| `MCP_ENABLED` | `true` | `false` disables `/mcp` |
| `MCP_API_KEY` | _(none)_ | When set, `/mcp` requires `Authorization: Bearer <key>` |
| `GRAFANA_LOKI_URL` / `GRAFANA_LOKI_USER` / `GRAFANA_LOKI_API_KEY` | _(none)_ | Grafana Cloud Loki for visitor analytics. Without all three, visits are only logged. |
| `APP_VISITS_ENABLED` | `true` | `false` records no visits |
| `ADMIN_API_KEY` | _(none)_ | Seeds the admin key. Only a salted PBKDF2 hash is kept, in MongoDB `admin_keys` (`_id: "admin"`), read on every check. Set the variable once so the hash is stored, then it can be removed. Without MongoDB the variable must stay set. No key anywhere means the Advanced actions return 403. Startup logs the key's length and fingerprint. |
| `APP_RATE_LIMIT_ENABLED` | `true` | `false` turns off the per-client limit |
| `APP_RATE_LIMIT_API_CAPACITY` | `120` | Requests per client per window on `/api/**` |
| `APP_RATE_LIMIT_API_WINDOW_SECONDS` | `60` | Window for `/api` |
| `APP_RATE_LIMIT_MCP_CAPACITY` | `60` | Requests per client per window on `/mcp` |
| `APP_RATE_LIMIT_MCP_WINDOW_SECONDS` | `60` | Window for `/mcp` |

When history is enabled, startup creates a unique index on `snapshots.timestamp`. Existing duplicate timestamps are removed (the first `_id` in each group is kept) and the failure is logged instead of stopping the app.

## Data sources

Calculated in Orbitly, and named in the card popups:

| Card | Source |
|---|---|
| Moon | Paul Schlyter, lunar and solar elements |
| Solar system | JPL approximate planetary positions (E. M. Standish); Sun–Earth from Orbitly's mean-anomaly orbit |
| Earth | NOAA solar calculator (daylight, and sunrise and sunset as UTC clock times); IAU obliquity; vis-viva speed |
| Upcoming events | Average solstice dates; early-January perihelion and early-July aphelion |
| Earth–Moon tides | Equilibrium tide (lunar and solar terms) on Paul Schlyter's lunar and solar elements |
| Radiant sky | IMO working list and IAU Meteor Data Center parameters, with Orbitly's moon phase |
| History | The same snapshot fields, stored for the chart |
| Deep space | JPL Horizons for James Webb on each refresh; Horizons state vectors for Voyager 1, Voyager 2, and New Horizons |

Fetched by the server (not written into the snapshot, history, Awtrix, or `/mcp`, except Kp, TLE altitudes, and people in space, which are on the snapshot):

| Data | Upstream |
|---|---|
| Snapshot Kp | NOAA SWPC planetary K-index |
| Space weather and aurora oval | NOAA SWPC: planetary K-index, forecast, NOAA scales, RTSW magnetic field and solar wind, OVATION oval |
| Solar X-ray and sunspots | NOAA SWPC GOES primary X-rays and the observed solar-cycle file |
| Earth-directed CMEs | [NASA DONKI](https://ccmc.gsfc.nasa.gov/tools/DONKI/), only when `NASA_API_KEY` is set |
| James Webb distance | JPL Horizons API |
| Altitudes, constellation counts, TLE fallback | [tle.ivanstanojevic.me](https://tle.ivanstanojevic.me/) |
| People in space | [corquaid/international-space-station-APIs](https://github.com/corquaid/international-space-station-APIs) |
| Launches and the next crewed chip | [Launch Library 2](https://ll.thespacedevs.com/2.2.0/launch/upcoming/) (The Space Devs) |
| ISS, Tiangong, Hubble elements | [CelesTrak](https://celestrak.org/) OMM, catalogue numbers 25544, 48274, 20580 |
| Close approaches | [JPL CNEOS CAD](https://ssd-api.jpl.nasa.gov/doc/cad.html) (`dist-max` 0.05 AU, 60 days ahead) |
| Bright comets | [COBS](https://cobs.si/) |
| Meteor peaks and eclipses | International Meteor Organization working list, and the NASA eclipse catalogue through 2030, compiled into `SkyEvents` |

Calculated in the browser from those feeds, with libraries vendored under `src/main/resources/static/vendor/` (see `vendor/README.md`):

| Feature | Library or file |
|---|---|
| Tonight, meteor radiant altitude, pass darkness | astronomy-engine 2.1.19 (MIT) |
| Ground tracks and passes above 10° | satellite.js 6.0.1 (MIT) |
| Solar System in Motion | JPL Keplerian elements (same tables as the server); astronomy-engine for constellations and altitude |
| Near Earth orbits, Overhead compass | satellite.js and astronomy-engine |
| Map outline | Natural Earth 1:110m land, public domain (`world-110m.json`) |
| Cloud cover near a shower peak | Open-Meteo, called by the browser. Coordinates are sent only to Open-Meteo. |

## Attributions

Orbitly stands on other people's data, methods, and code. Thank you to all of them. The dashboard names each source in the card's **Data source** popup, and the feed routes return the attribution strings listed under [REST API](#rest-api).

### Data services

| Provider | What Orbitly uses | Credit shown |
|---|---|---|
| [NOAA Space Weather Prediction Center](https://www.swpc.noaa.gov/) | Planetary Kp and forecast, NOAA scales, solar wind and magnetic field, the OVATION aurora oval, GOES X-rays, and the observed sunspot number | "Space weather data by NOAA SWPC", "Solar data by NOAA SWPC" |
| [NASA DONKI](https://ccmc.gsfc.nasa.gov/tools/DONKI/) (Community Coordinated Modeling Center, NASA GSFC), via [api.nasa.gov](https://api.nasa.gov/) | Earth-directed coronal mass ejections, only when `NASA_API_KEY` is set | "Solar data by NOAA SWPC & NASA DONKI" |
| [NASA/JPL Horizons](https://ssd.jpl.nasa.gov/horizons/) | James Webb's distance, and the state vectors Voyager 1, Voyager 2, and New Horizons are propagated from | Data source popup |
| [NASA/JPL CNEOS close-approach API](https://ssd-api.jpl.nasa.gov/doc/cad.html) | Upcoming asteroid close approaches | "Close-approach data by NASA/JPL CNEOS" |
| [CelesTrak](https://celestrak.org/) | Orbital elements for the ISS, Tiangong, and Hubble | "Orbital elements by CelesTrak" |
| [TLE API](https://tle.ivanstanojevic.me/) by Ivan Stanojević | Altitudes, Starlink and Kuiper counts, and the fallback when CelesTrak cannot be reached | Data source popup |
| [International Space Station APIs](https://github.com/corquaid/international-space-station-APIs) by corquaid | People in space and the craft they are on | Data source popup |
| [Launch Library 2](https://thespacedevs.com/) by The Space Devs | Upcoming launches and the next crewed flight | "Launch data by The Space Devs" |
| [COBS Comet Observation Database](https://cobs.si/) | Upcoming bright comets | "Comet observations by COBS" |
| [Open-Meteo](https://open-meteo.com/) | Cloud cover on a meteor shower's peak night, requested by the browser for a saved location. Open-Meteo data is licensed [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/) | "Weather data by Open-Meteo.com" |

### Catalogues and methods

| Source | Used for |
|---|---|
| Paul Schlyter, [How to compute planetary positions](https://stjarnhimlen.se/comp/ppcomp.html) | The Moon's position, phase, distance, moonrise and moonset, and the tide calculation |
| E. M. Standish, [Keplerian elements for approximate positions of the major planets](https://ssd.jpl.nasa.gov/planets/approx_pos.html) (NASA/JPL) | Planet distances and the Solar System in Motion view |
| [NOAA solar calculator](https://gml.noaa.gov/grad/solcalc/calcdetails.html), after Jean Meeus, *Astronomical Algorithms* | Daylight, sunrise, and sunset |
| IAU obliquity of the ecliptic | Earth's axial tilt |
| [International Meteor Organization](https://www.imo.net/resources/) working list, and the [IAU Meteor Data Center](https://www.iaumeteordatacenter.org/) | Meteor shower windows, peaks, rates, speeds, parent bodies, and radiants ("Shower parameters by the IMO and the IAU Meteor Data Center") |
| [NASA eclipse catalogue](https://eclipse.gsfc.nasa.gov/eclipse.html) (Fred Espenak, NASA GSFC) | Solar and lunar eclipses through 2030 |
| [moonphases.co.uk](https://moonphases.co.uk/moon-phases) | Reference for where each named moon phase begins and ends |

### Software

Bundled with the dashboard (see [`vendor/README.md`](src/main/resources/static/vendor/README.md) for pinned versions):

| Library | Licence | Used for |
|---|---|---|
| [astronomy-engine](https://github.com/cosinekitty/astronomy) 2.1.19, © Don Cross | MIT | Tonight, radiant altitude, the overhead compass, and darkness checks, all in the browser |
| [satellite.js](https://github.com/shashwatak/satellite-js) 6.0.1, © Shashwat Kandadai | MIT | Ground tracks, passes, and the Near Earth orbits |
| [Natural Earth](https://www.naturalearthdata.com/) 1:110m land | Public domain | The Overhead map outline |
| [Chart.js](https://www.chartjs.org/) 4.5.1, loaded from jsDelivr | MIT | The Historical Data chart |

The server is built on [Spring Boot](https://spring.io/projects/spring-boot), [Spring AI](https://spring.io/projects/spring-ai) (the MCP server), [Jackson](https://github.com/FasterXML/jackson), and the [MongoDB Java driver](https://www.mongodb.com/docs/drivers/java/sync/current/), all under the Apache License 2.0. The LED clock runs [Awtrix](https://blueforcer.github.io/awtrix3/), which Orbitly talks to but does not ship.

## Running with Docker

Create an env file and do not commit it:

```
AWTRIXHOSTNAME=http://your-awtrix-device.local
LATITUDE=53.4808
LONGITUDE=-2.2426
# Optional. Leave blank to skip NASA DONKI.
NASA_API_KEY=
# Optional brightness cut-off for bright comets. Default 10.
FEEDS_COMETS_MAX_MAG=10
```

`docker-compose.yml` starts the app from `jamieharwood/moonphase:latest`, MongoDB 8 (published on **27017**), nginx, and certbot. History is enabled. The dashboard is on port **8081**. <!-- // pragma: allowlist secret -->

```bash
docker compose up -d
```

Connect to MongoDB with [Compass](https://www.mongodb.com/products/compass) at `mongodb://<host-ip>:27017`. Snapshots are in the `moonphase` database, collection `snapshots`. Change `SERVER_PORT` in the compose file to move the dashboard port.

`docker-compose.nas.yml` is the NAS layout: MongoDB is not published on the LAN, and an optional `cloudflared` service starts with the `tunnel` profile.

1. In Cloudflare, **Zero Trust → Networks → Tunnels**, create a Cloudflared tunnel and copy the token.
2. Add a public hostname (for example `orbitly.example.com`) of type HTTP aimed at `moonphase-app:8081`.
3. In `.env` next to the compose file:

   ```
   CLOUDFLARE_TUNNEL_TOKEN=<token>
   COMPOSE_PROFILES=tunnel
   MCP_API_KEY=<openssl rand -hex 32>
   ADMIN_API_KEY=<openssl rand -hex 32>
   ```

4. `docker compose -f docker-compose.nas.yml up -d`.

An SSE comment every 30 seconds keeps the stream open through Cloudflare's 100-second idle timeout. Set `MCP_API_KEY` and `ADMIN_API_KEY` before the hostname is public, or put it behind Cloudflare Access.

`docker-compose.dev.yml` builds the image locally. `docker-compose.deploy.yml` runs a published image with host networking.

Pull with `docker pull jamieharwood/moonphase:latest`, or build with `docker build -t jamieharwood/moonphase:latest .`. <!-- // pragma: allowlist secret -->

Generate keys with `openssl rand -hex 32`. Never commit a real `NASA_API_KEY`, `MCP_API_KEY`, `ADMIN_API_KEY`, or Grafana token.

## Building and tests

```bash
./gradlew bootJar
./gradlew bootRun          # dashboard at http://localhost:8080
./gradlew test
./gradlew test --tests "org.iHarwood.calculation.CalculationOrchestratorTest"
```

Browser-side logic (orrery, tides, layout, tour, passes, and the rest) is tested with Node's built-in runner:

```bash
node --test 'src/test/js/*.test.mjs'
```

Tests in the default package (`src/test/java/*.java`) are mixed: `DayLightTest`, `EarthAxialTiltTest`, `EarthSpeedTest`, and `EquinoxCalculatorTest` are JUnit. The moon-phase `main()` scripts (`MoonPhaseDebugTest`, `PhaseBoundaryTest`, `JulianDayTest`, and the rest) are not run by `./gradlew test`.

## How it fits together

`Main` runs the cron and one pass at startup. `CalculationOrchestrator` is the only place an `AstronomicalSnapshot` is built. The snapshot is published to the dashboard before Awtrix is pushed, so a slow clock does not hold the page. A `ReentrantLock` with `tryLock()` skips an overlapping cron and manual refresh instead of queueing it.

`org.iHarwood.feeds` caches the NOAA, Launch Library, CelesTrak, CNEOS, COBS, and optional DONKI responses in memory, behind `FeedsController`. Those payloads stay off the snapshot, off history, off Awtrix, and off `/mcp`. `org.iHarwood.meteors` and `org.iHarwood.tides` are calculated on the server with no upstream call, and stay off those as well.

`HistoryService` writes MongoDB only when `app.history.enabled=true`. Boot's Mongo auto-configuration is excluded; `MongoConfig` creates the client itself. Code that touches history takes `Optional<HistoryService>`.

`AstronomicalDataService` holds the latest snapshot and the SSE subscribers, and writes history only for the cron run. `DashboardController`, the feed controller, and visitor analytics exist only for a servlet app.

## Awtrix apps

Pushed on every scheduled or manual run, to `/api/custom` on the device, in small parallel batches. A per-cycle circuit breaker skips the rest once the device is unreachable. Each push is tried 3 times, 2 seconds apart. The Kp label is prefixed with `⚡` when Kp ≥ 5.

| App name | Content | Icon |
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
| `lightMars` | Light-travel time to Mars | `LIGHT` |
| `lightJupiter` | Light-travel time to Jupiter | `LIGHT` |
| `auroraKp` | Current Kp (`⚡Kp5.0` during storms) | `AURORA` |
| `tides` | Equilibrium tide: `Spring`, `Neap` or `Tide` (in between) and the tidal index, e.g. `Spring 1.72` | `TIDES` |
| `meteors` | Soonest meteor shower peak: `Geminids 3d`, or `Geminids peak` on the day | `METEOR` |

The icon is the name of an image in the device's `/ICONS` folder (upload it in the Awtrix web interface under Icons). An app whose icon file is missing shows its text with no icon. `tides` and `meteors` are calculated on the server, like the dashboard's Tides and Radiant sky cards, with no extra network call.
