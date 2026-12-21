# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## Commands

```bash
# Build
./gradlew bootJar

# Run locally (web dashboard on http://localhost:8080)
./gradlew bootRun

# Run all tests
./gradlew test

# Run a single test class
./gradlew test --tests "org.iHarwood.calculation.CalculationOrchestratorTest"

# Run a single test method
./gradlew test --tests "org.iHarwood.calculation.CalculationOrchestratorTest.computeForDate_leoFieldsAreZero"

# Build and run with Docker (app on 8081 + MongoDB + nginx HTTPS; see also docker-compose.dev.yml / docker-compose.deploy.yml)
docker compose up -d

# Build Docker image locally
docker build -t jamieharwood/moonphase:latest .
```

```bash
# Browser-side JS tests (Node's built-in runner; CI runs each file on its own)
node --test 'src/test/js/*.test.mjs'
node --test src/test/js/orrery.test.mjs
```

Tests in the default package (`src/test/java/*.java`) are mixed: `DayLightTest`, `EarthAxialTiltTest`, `EarthSpeedTest`, `EquinoxCalculatorTest` are JUnit; the moon-phase ones (`MoonPhaseDebugTest`, `PhaseBoundaryTest`, `JulianDayTest`, etc.) are `main()`-method diagnostic scripts that `./gradlew test` does not run.

## Architecture

**Orbitly** (repo and Docker image: MoonPhase / `jamieharwood/moonphase`) is a Spring Boot 4.1 / Java 25 application that computes astronomical data on a cron schedule, pushes it to an [Awtrix](https://awtrixdocs.blueforcer.de/) LED matrix device, and serves it through a web dashboard with SSE-based live updates.

### Core data flow

1. `Main.java` — implements `ApplicationRunner` (first update runs once the full context is ready) and holds the `@Scheduled(cron = "${app.cron}")` `scheduledUpdate()`. **Only the cron run records history**: the start-up run and `update()` (manual refresh) publish the live snapshot with `recordHistory=false`. A `ReentrantLock` with `tryLock()` makes overlapping triggers (cron vs. manual refresh) skip rather than queue. It contains no compute logic — it calls the orchestrator in two phases: `computeCurrentResult()` → publish snapshot to the dashboard/SSE → `deliverSideEffects()`. This ordering keeps the web UI responsive when the Awtrix device is slow or offline.

2. `CalculationOrchestrator` (`calculation/`) — the single place where `AstronomicalSnapshot`s are built. `computeCurrentResult()` builds the live snapshot plus the list of pending Awtrix pushes (`LiveComputeResult`) without side effects; `deliverSideEffects()` pushes to Awtrix; `computeCurrent()` does both (used by tests); `computeForDate()` builds historical snapshots for backfill (no Awtrix, no live fetches). Unit-tested in `CalculationOrchestratorTest` with a mocked `AwtrixPusher`.

3. `AstronomicalSnapshot` — an immutable record (builder pattern) holding all computed values for a single point in time. Serialized to JSON for both SSE broadcast and the REST API.

4. `AstronomicalDataService` — holds the latest snapshot in memory, manages a `CopyOnWriteArrayList<SseEmitter>` of live subscribers, and persists to `HistoryService` only when `publishSnapshot(snapshot, true)` (the cron run). Only instantiated when running as a servlet (`@ConditionalOnWebApplication`).

5. `DashboardController` — REST + SSE endpoints: `GET /api/data`, `GET /api/events` (SSE), `GET /api/health`, `POST /api/refresh` (runs `Main.update()` on the shared executor; returns 202, or 429 if a refresh is already running), `GET /api/history` (`limit` 1–10000, default 60; 400 outside that), `GET /api/history/monthly` (per-month aggregate for the "Monthly by year" chart; sums `HistoryService.SUMMED_METRICS`, averages the rest), `GET /api/history/export` (same 1–10000 cap, default 10000), `GET /api/sky-events` (meteor showers and eclipses, from `SkyEvents`; optional `from` date), `POST /api/history/populate` (async, `days` 1–80000, trimmed to 1900-01-01, upserted by timestamp in 1000-doc batches; 400 outside the range, 429 if one is already running), `DELETE /api/history`. `security/RateLimitFilter` limits `/api` and `/mcp` per client (bearer, else `CF-Connecting-IP`, else remote address) and returns 429 with `Retry-After`. `health/SnapshotHealthIndicator` reports `STARTING` to Actuator until the first snapshot exists.

6. `AwtrixPusher` (`integration/awtrix/`) — dedicated component for all Awtrix HTTP communication. `pushAll()` sends apps in small parallel batches (to avoid overwhelming the ESP32) with a per-cycle circuit breaker that skips remaining pushes once the device is unreachable, plus retries (3 attempts, 2s delay), success/failure counters, and startup connectivity check. The live run pushes the `tides` and `meteors` apps too (`CalculationOrchestrator.tideLabel` / `meteorLabel`, from `TidalMechanics` and `MeteorShowerCalendar`; no network call). Delegates each push to `APIPost`, which holds the `IconType` enum, serialises the payload to JSON via Jackson, and executes the HTTP POST.

7. `mcp/AstronomyMcpTools` — Spring AI MCP server (Streamable HTTP at `/mcp`, `spring-ai-starter-mcp-server-webmvc`). `@McpTool` methods are read-only views over `AstronomicalDataService`, `Main.calculateSnapshotForDate()`, `HistoryService`, and the server-side calculations `MeteorShowerCalendar` (`get_meteor_showers`) and `TidalMechanics` (`get_tides`); they must never trigger refreshes, Awtrix pushes or history writes. `McpInputSchemaPostProcessor` copies `@McpParamConstraints` onto the published input schema (ISO date pattern and 1900-01-01..2100-12-31, history `limit` 1–500 default 60, `metric` enum of `HistoryService.ALLOWED_METRICS`, sky-event `count` 1–40, tide `latitude` −90..90 and `longitude` −180..180) because the generator only emits description and required. Handler checks stay as the backstop. `mcp/McpConfig` registers `McpAuthFilter` (bearer token) only when `MCP_API_KEY` is set. Tool errors are signalled by throwing (Spring AI returns them as `isError` results).

8. `HistoryService` — persists snapshots to MongoDB; only active when `app.history.enabled=true`. The `METRIC_EXTRACTORS` map is the single source of truth for which metrics are graphable. A new metric also needs an `<option>` in `index.html`'s `#metric-select` and an `m_<metric>` label in every `i18n.js` language; `HistoryMetricOptionsTest` fails until all three agree. `tidalIndex` is stored as a nullable `Double`: documents saved before it existed read `null`, and `HistoryService.tidalIndexOf` recalculates it from the timestamp (`TidalMechanics.tidalIndex`).

9. `visits/` — visitor analytics. `app.js` posts each page load/refresh (not with Global Privacy Control; Do Not Track is not honoured) to `POST /api/hello` (`VisitController`, always 204; `/api/visit` is still accepted). Keep the path neutral: blockers drop analytics-looking paths. `VisitRecord` builds the record: time, event (`load`/`reload`/`back_forward`), an anonymous daily-salted visitor ID (`VisitorIds`, salt in memory only), Cloudflare location headers (`CF-IPCountry`, `cf-ipcity`, …), browser/OS/device (`UserAgents`; bots dropped), the site `host` (from the `Host` header: lower case, no port or `www.`, so visits to getorbitly.app and older domains can be told apart) and sanitised page fields. Never store or send IP addresses or full user agents. `LokiShipper` batches records to Grafana Cloud Loki's push API (stream `{service_name="orbitly", source="web", event=…}`, JSON line) every `app.visits.flush-ms`, keeping them in memory while Loki is down. Home Assistant integration polls of `/api/data` and `/api/sky-events` (`User-Agent` `OrbitlyHomeAssistant/<version>`) are recorded once per install, version and UTC day on `source="ha"` (same `VisitorIds` hash; `country` from `CF-IPCountry`; no raw IP). When Loki is configured, a daily job reads `https://analytics.home-assistant.io/custom_integrations.json` and ships the `orbitly` total (`ha_analytics_active`, `0` when absent) and version map on `source="hacs"`. `grafana/orbitly-visitors-dashboard.json` is the importable dashboard; web panels are scoped to `source="web"`.

10. `feeds/` — in-memory NOAA SWPC cache (`FeedCache`, `FeedHttp`) behind `GET /api/space-weather` and `GET /api/aurora/oval`, Launch Library 2 upcoming launches behind `GET /api/launches` (`LaunchesFeed`: one upstream call per refresh, 30 min fresh / 6 h stale, `429` hold-off from `Retry-After` or the throttle body), `GET /api/solar-activity` (`SolarActivityFeed`: GOES X-ray 10 min / 6 h, monthly sunspots 12 h / 48 h, and NASA DONKI CMEs 3 h / 24 h only when `NASA_API_KEY` is set; a blank key skips DONKI with no outbound call, the key is never sent to the browser and is masked in logs, and there is no `DEMO_KEY` fallback), CelesTrak OMM elements for ISS (`25544`), Tiangong / Tianhe (`48274`) and Hubble (`20580`) behind `GET /api/satellites/elements` (`SatelliteElementsFeed`: fixed allow-list, 2 h fresh / 24 h stale, TLE fallback at `tle.ivanstanojevic.me` when CelesTrak is unreachable), JPL CNEOS close approaches behind `GET /api/asteroids` (`AsteroidsFeed`: 12 h fresh / 48 h stale, `max` 1–20 default 8), and COBS upcoming bright comets behind `GET /api/comets` (`CometsFeed`: 6 h fresh / 48 h stale, soonest first, `app.feeds.comets.max-mag` default 10; the magnitude is the fainter of COBS's return and an orbit estimate at least 20° from the Sun). It does not write `AstronomicalSnapshot`, history, Awtrix, or `/mcp`. `AuroraKpFetcher` still fills the snapshot's single Kp value on its own schedule. `app.feeds.enabled` (default true) works with history turned off.

11. `meteors/` and `tides/` — calculated on the server, no upstream call and no key. `GET /api/meteor-showers` (`MeteorShowersController`, optional `date` clamped to 1900-01-01..2100-12-31) returns the annual showers from `MeteorShowerCalendar` (IMO / IAU parameters kept in step with `SkyEvents`, status `active`/`peaking`/`peaking_soon`/`upcoming`, a moon rating from `MoonPhase`) in the feed envelope (`data`, `fetchedAt`, `stale`, `attribution`), held per date for 30 min by `MeteorShowerCache`. `GET /api/tides` (`TidesController`, 10 min public cache) returns `TidalMechanics.report(now)`: the equilibrium tide over one synodic month from `MoonEphemeris`, with spring/neap dates. It is not a coastal tide prediction. Like `feeds/`, neither writes the snapshot, history, Awtrix or `/mcp`.

### Calculation modules (`MoonPhaseModule/`)

Each module is a pure-static utility class with two method styles:
- `*Now()` — reads current `ZonedDateTime` internally (used by the live compute path)
- `*(ZonedDateTime)` or `*(LocalDate)` — accepts a specific time (used by `computeForDate()` for historical backfill)

Key modules: `MoonPhase`, `MoonEphemeris`, `MoonDistance`, `SunDistance`, `SunriseSunset`, `PlanetDistance` (interface), `Planets` (enum), `VoyagerDistance`, `NewHorizonsDistance` (via `SpacecraftTrajectory`), `JamesWebbDistance` (live, JPL Horizons), `LeoDataFetcher` (live TLE data from `tle.ivanstanojevic.me`, people-in-space from corquaid's ISS API), `AuroraKpFetcher` (live Kp index from NOAA), `LightTravelTime`, `DayLight`, `EarthSpeed`, `EarthAxialTilt`, `EquinoxCalculator`, `PerihelionAphelion`, `MoonRiseSet` (next moonrise/moonset), `TidalMechanics` (equilibrium tide for the tides card), `SkyEvents` (meteor showers and eclipses to 2030), `DateUtils`.

### Important design constraints

- **LEO data and JWST are live-only.** `LeoDataFetcher` fetches real-time data (TLE API + people-in-space JSON) and `JamesWebbDistance` fetches JWST's range from JPL Horizons (its L2 halo orbit can't be modelled offline). Historical snapshots (`computeForDate`) set LEO fields to `0` and JWST to `-1`.
- **Ephemeris accuracy is tested against JPL Horizons.** Planets use JPL's Keplerian element tables (`Planets`/`PlanetDistance`, 3-D Kepler solution), the Moon uses `MoonEphemeris` (lunar perturbation terms; phase from the true Sun–Moon elongation), and Voyager/New Horizons integrate two-body motion from Horizons state vectors (`SpacecraftTrajectory`). `EphemerisAccuracyTest` holds Horizons reference values — keep it passing when touching these. For Mars/Jupiter/Saturn, `*DistanceAu` is Earth→planet (history/Awtrix) and `*HelioDistanceAu` is Sun→planet (dashboard, light times).
- **MongoDB is gated by `app.history.enabled`.** Boot 4 Mongo auto-configurations are always excluded (`MongoAutoConfiguration`, `DataMongoAutoConfiguration`, `DataMongoRepositoriesAutoConfiguration`); `MongoConfig` and `HistoryService` are `@ConditionalOnProperty(app.history.enabled=true)` and create the Mongo beans manually. Defaults to `false`; `docker-compose.yml` enables it alongside its bundled MongoDB. Code that touches history must handle `Optional<HistoryService>`.
- **Headless mode.** Set `SPRING_MAIN_WEB-APPLICATION-TYPE=none` to disable Tomcat entirely. `AstronomicalDataService` and `DashboardController` are both `@ConditionalOnWebApplication` for this reason. The space-weather feeds are too: with no web server they are not created. `spring.main.keep-alive=true` keeps the JVM running without Tomcat (the virtual-thread scheduler's threads are daemons, so otherwise it exits after the start-up update); `HeadlessKeepAliveTest` guards it.
- **Space-weather feeds stay off the snapshot.** `org.iHarwood.feeds` caches NOAA SWPC on its own. Do not fold that payload into `AstronomicalSnapshot`, `AuroraKpFetcher`, history metrics, Awtrix, or the MCP tools.

### Configuration

All config can be set via environment variables. Key ones:

| Variable | Default | Notes |
|---|---|---|
| `AWTRIXHOSTNAME` | `http://moonclock.local` | Awtrix device base URL |
| `LATITUDE` / `LONGITUDE` | `51.4769` / `0.0` | Decimal degrees for daylight/sunrise calculations |
| `CRON_SCHEDULE` | `0 0 0 * * *` | Spring cron, evaluated in UTC (runs daily at 00:00 UTC) |
| `SERVER_PORT` | `8080` (local) / `8081` (Docker) | Dashboard port |
| `APP_HISTORY_ENABLED` | `false` | Set `true` + provide MongoDB URI |
| `APP_HISTORY_RETENTION_DAYS` | `0` | Days of history to keep (0 = unlimited); purges nightly at 03:00 UTC |
| `FEEDS_ENABLED` | `true` | NOAA feeds for the aurora strip. In memory only; history can stay off |
| `FEEDS_SPACE_WEATHER_TTL` / `FEEDS_SPACE_WEATHER_STALE` | `10m` / `6h` | Fresh TTL and stale-if-error window for `/api/space-weather` |
| `FEEDS_AURORA_OVAL_TTL` / `FEEDS_AURORA_OVAL_STALE` | `30m` / `6h` | Fresh TTL and stale-if-error window for `/api/aurora/oval` |
| `FEEDS_LAUNCHES_TTL` / `FEEDS_LAUNCHES_STALE` | `30m` / `6h` | Fresh TTL and stale-if-error window for `/api/launches` |
| `FEEDS_SOLAR_XRAY_TTL` / `FEEDS_SOLAR_XRAY_STALE` | `10m` / `6h` | GOES X-ray half of `/api/solar-activity` |
| `FEEDS_SOLAR_SUNSPOT_TTL` / `FEEDS_SOLAR_SUNSPOT_STALE` | `12h` / `48h` | Monthly sunspot number |
| `FEEDS_SOLAR_CME_TTL` / `FEEDS_SOLAR_CME_STALE` | `3h` / `24h` | NASA DONKI CME lookup, only when `NASA_API_KEY` is set |
| `NASA_API_KEY` | _(none)_ | Optional DONKI key (`app.feeds.nasa-api-key`). Supplied on the NAS, never committed. Blank skips DONKI; X-ray and sunspots still work. The key is not sent to the browser and is masked in logs |
| `FEEDS_SATELLITE_ELEMENTS_TTL` / `FEEDS_SATELLITE_ELEMENTS_STALE` | `2h` / `24h` | Fresh TTL and stale-if-error window for `/api/satellites/elements`. 2 h matches CelesTrak's one-pull rule |
| `FEEDS_ASTEROIDS_TTL` / `FEEDS_ASTEROIDS_STALE` | `12h` / `48h` | Fresh TTL and stale-if-error window for `/api/asteroids` (NASA/JPL CNEOS). Browser cache is half the fresh TTL (`max-age=21600`) |
| `FEEDS_COMETS_TTL` / `FEEDS_COMETS_STALE` | `6h` / `48h` | Fresh TTL and stale-if-error window for `/api/comets` (COBS). Browser cache is half the fresh TTL (`max-age=10800`) |
| `FEEDS_COMETS_MAX_MAG` | `10.0` | `app.feeds.comets.max-mag`. An upcoming return fainter than this is left off the card |
| `SPRING_DATA_MONGODB_URI` | _(none)_ | e.g. `mongodb://localhost:27017/moonphase` |
| `MCP_ENABLED` | `true` | MCP server at `/mcp` |
| `MCP_API_KEY` | _(none)_ | If set, `/mcp` requires `Authorization: Bearer <key>` |
| `GRAFANA_LOKI_URL` / `GRAFANA_LOKI_USER` / `GRAFANA_LOKI_API_KEY` | _(none)_ | Grafana Cloud Loki for visitor analytics (`visits/LokiShipper`), Home Assistant install sightings (`source="ha"`) and the daily Home Assistant Analytics sample (`source="hacs"`, 04:20 UTC, override with `APP_VISITS_HA_ANALYTICS_CRON`). Without all three, web visits and HA install sightings are only logged; the Analytics fetch does not run. `APP_VISITS_ENABLED=false` turns recording off |
| `ADMIN_API_KEY` | _(none)_ | Seeds the admin key for `POST /api/refresh`, `POST /api/history/populate` and `DELETE /api/history` (`Authorization: Bearer <key>`, checked by `security/AdminAuthFilter`). `security/AdminKeyStore` keeps only a salted PBKDF2 hash (`AdminKeyHash`) in MongoDB `admin_keys` (`_id: "admin"`), read on every check; the variable can be removed once stored, and without MongoDB it is hashed in memory. No key anywhere = those actions answer 403. The dashboard's menu unlocks them in its Advanced section (`/api/admin/status`, `/api/admin/verify`) and keeps the key in local storage. Never commit a real key |
| `APP_RATE_LIMIT_ENABLED` | `true` | Per-client limit on `/api` and `/mcp` (`security/RateLimitFilter`) |
| `APP_RATE_LIMIT_API_CAPACITY` / `APP_RATE_LIMIT_API_WINDOW_SECONDS` | `120` / `60` | `/api/**` budget. 429 + `Retry-After` when exceeded |
| `APP_RATE_LIMIT_MCP_CAPACITY` / `APP_RATE_LIMIT_MCP_WINDOW_SECONDS` | `60` / `60` | `/mcp` budget, separate from `/api` |

### Frontend

Static files in `src/main/resources/static/`. The dashboard (`index.html` + `app.js`) is a PWA with a service worker. It connects to `/api/events` (SSE) for snapshot updates and uses Chart.js for the historical graph. The `↻ Refresh` button calls `POST /api/refresh`. `feeds.js` polls `/api/space-weather` and `/api/aurora/oval` for the aurora strip and does not own the snapshot. `solar-activity.js` uses that same poll for `/api/solar-activity` (the card beside the aurora strip). `launches.js` uses it for `/api/launches` (the upcoming-launches card and the next-crewed chip on People in Space). `passes.js` and `sky-map.js` use it for `/api/satellites/elements`: a ground-track map and passes above 10°, calculated in the browser from the latest elements (never described as real-time). `alerts.js` raises the meteor-peak and satellite-pass browser notifications: it listens for `orbitly:meteor-outlook` (sent by `meteors.js` once tonight's cloud check has finished) and `orbitly:passes` (sent by `passes.js` after each prediction), decides in the browser with no network call, and remembers what it announced in `localStorage`. Storm and full-moon notifications stay in `app.js`. `small-bodies.js` uses the same poll for `/api/asteroids` and `/api/comets` (the next close approaches and up to five upcoming bright comets, soonest first; both cards stay hidden when there is nothing still ahead). A saved location stays in `localStorage`.

Interactive canvas views keep their geometry in a DOM-free `*-math.js` file (tested from `src/test/js/`) beside the drawing file, and none of them refresh the snapshot or call the network on their own:
- `orrery.js` / `orrery-math.js` — Solar System in Motion: an angled, draggable, zoomable orrery (Mercury to Pluto) from the same JPL Keplerian tables as the server, with astronomy-engine for constellations and altitude.
- `near-earth.js` / `near-earth-math.js` — a draggable Earth on the Near Earth card. ISS, Tiangong and Hubble use the `/api/satellites/elements` orbits once loaded; Starlink and Kuiper shells use typical altitude and inclination. Radii are exaggerated; the readout stays in km.
- `encounter.js` / `encounter-math.js` — a schematic Earth–Moon flyby at each close approach's miss distance (in lunar distances). It cycles through the approaches; clicking a row in `small-bodies.js` focuses and pauses it.
- `meteor-showers.js` — the Radiant sky card, polling `/api/meteor-showers`. A sketch of each radiant (streaks follow ZHR, not a count), and with a saved location a compass bearing that follows the phone's compass.
- `sky-dome.js` — the zenith compass on the Overhead card (satellite passes, planets and the Moon for the saved place, and radiants within two days of a peak).
- `tonight-sky.js` — the altitude-through-the-night timeline on the Tonight card, from `tonight.js` samples, `/api/sky-events` and passes.
- `tides.js` — the Earth–Moon Tides card, drawing `/api/tides` with play/pause and a scrubber. A saved location adds equilibrium high and low times for the scrubbed instant.

Dashboard chrome: `cards.js` adds Maximize and the Data source popup to every card, and card links: maximizing writes `#<name>` (`OrbitlyCards.hashForCard`, the id without `card-`, or `overhead` / `space-weather`) with `history.replaceState`, and a hash on load (after `load`, because `layout.js` restores maximized cards while applying the saved order) or on `hashchange` maximizes that card (`cardForHash`). Tour steps (`tour-active`) do not write links. Every card in its `CATALOGUE` must have a link name (`cards.test.mjs`). `layout.js` lets the reader drag cards into a new order and hide them, saved only in this browser (one versioned `localStorage` record; cards it doesn't know are appended and shown). It is separate from the `hidden` attribute feed cards use while empty. `tour.js` is the guided tour (header **Tour** button or `T`; `→` skips). It maximizes each visible showcase card in turn with a caption from what that card drew, skips hidden ones, and puts the layout back on exit. Its dwell and loop settings are kept in `localStorage`. Night mode must dim every new view (`night-mode.test.mjs`).

The animated moon is ported from (and kept in step with) the Orbitly desktop app: `flight.js` holds the flight paths and Sky Calendar shows (a port of its `flight.py` / `skyshow.py`) and `spaceart.js` the canvas drawings (`spaceart.py` / `moonart.py`). Now and then the rocket leaves its landing loop for an outing over the whole page (a tour, the catch tower, Mars with a landing, the other planets and Pluto, or JWST / Voyager / New Horizons), near-Earth craft (ISS, Tiangong, Hubble, Starlink and Kuiper trains) drift across, meteors fly on shower nights (±2 days of the peak), and eclipses play on the moon on their day. These draw on `#flight-layer`, a fixed see-through canvas that never takes clicks; they only run with the animated graphic on and not under `prefers-reduced-motion`. From the browser console, `orbitlyDemo.outing('saturn')`, `orbitlyDemo.pass('starlink')`, `orbitlyDemo.day('2027-08-02')` and `orbitlyDemo.state()` force and inspect them. New static files must be added to `service-worker.js`'s precache list, and its cache name (`orbitly-vN`) bumped whenever a static file changes. `src/test/js/service-worker.test.mjs` checks that everything `index.html` loads is precached and every precached file exists; other tests only check that a versioned name is present, so a bump is a one-line change.

The dashboard is translated (English, German, Spanish, French, Portuguese) by `i18n.js`: static text uses `data-i18n` / `data-i18n-title` / `data-i18n-aria` / `data-i18n-label` attributes and `app.js` calls `I18n.t()` / `I18n.plural()`; never hard-code user-visible English in `app.js`. Most strings are shared with the Orbitly Android app's resources. Theme keys are neutral names (`monochrome`, `mission`, …); `index.html` migrates choices saved under the old organisation-named keys.

### Spring Boot 4.1 notes
- Starter: `spring-boot-starter-webmvc` (preferred over deprecated `spring-boot-starter-web`)
- Virtual threads: `spring.threads.virtual.enabled=true` plus a shared virtual-thread `ExecutorService` bean (`applicationTaskExecutor`) in `config/AppConfig` — use it for background work instead of creating threads/executors
- Typed config: `AppProperties` / `AwtrixProperties` (`@ConfigurationProperties`)
- Jackson 3: inject Boot `JsonMapper` in Spring components; static utilities use `JsonMapper.shared()`
- Observability: Actuator at `/actuator/health` (liveness/readiness); domain health remains at `/api/health`
- Graceful shutdown: `server.shutdown=graceful`
