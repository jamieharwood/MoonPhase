package org.iHarwood.config;

import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.time.Duration;

/**
 * Typed application configuration bound from {@code app.*} / {@code awtrix.*} properties.
 */
@Validated
@ConfigurationProperties(prefix = "app")
public class AppProperties {

    /** Spring cron for the daily update (00:00 UTC), evaluated in UTC. */
    @NotBlank
    private String cron = "0 0 0 * * *";

    /** Observer latitude in decimal degrees (positive = North). */
    @DecimalMin("-90.0")
    @DecimalMax("90.0")
    private double latitude = 51.4769;

    /** Observer longitude in decimal degrees (positive = East). */
    @DecimalMin("-180.0")
    @DecimalMax("180.0")
    private double longitude = 0.0;

    private final History history = new History();

    /** NOAA space-weather feeds. Independent of {@link History}. */
    private final Feeds feeds = new Feeds();

    /** Anonymous display pairing. Persisted in MongoDB when history is enabled. */
    private final Devices devices = new Devices();

    public String getCron() {
        return cron;
    }

    public void setCron(String cron) {
        this.cron = cron;
    }

    public double getLatitude() {
        return latitude;
    }

    public void setLatitude(double latitude) {
        this.latitude = latitude;
    }

    public double getLongitude() {
        return longitude;
    }

    public void setLongitude(double longitude) {
        this.longitude = longitude;
    }

    public History getHistory() {
        return history;
    }

    public Feeds getFeeds() {
        return feeds;
    }

    public Devices getDevices() {
        return devices;
    }

    public static class History {
        private boolean enabled = false;
        /** Days of history to keep; 0 = unlimited. */
        private int retentionDays = 0;

        public boolean isEnabled() {
            return enabled;
        }

        public void setEnabled(boolean enabled) {
            this.enabled = enabled;
        }

        public int getRetentionDays() {
            return retentionDays;
        }

        public void setRetentionDays(int retentionDays) {
            this.retentionDays = retentionDays;
        }
    }

    /**
     * In-memory feeds behind {@code /api/space-weather}, {@code /api/aurora/oval}, {@code /api/launches},
     * {@code /api/solar-activity}, {@code /api/satellites/elements}, {@code /api/asteroids}, and
     * {@code /api/comets}. Turning history off does not turn these off.
     * Durations use Spring's style ({@code 10m}, {@code 6h}).
     */
    public static class Feeds {
        private boolean enabled = true;

        /** How long {@code /api/space-weather} is fresh before a background refresh. */
        @NotNull
        private Duration spaceWeatherTtl = Duration.ofMinutes(10);

        /** How long a failed refresh may keep serving the previous space-weather payload. */
        @NotNull
        private Duration spaceWeatherStale = Duration.ofHours(6);

        /** How long {@code /api/aurora/oval} is fresh before a background refresh. */
        @NotNull
        private Duration auroraOvalTtl = Duration.ofMinutes(30);

        /** How long a failed refresh may keep serving the previous aurora oval. */
        @NotNull
        private Duration auroraOvalStale = Duration.ofHours(6);

        /** How long {@code /api/launches} is fresh before a background refresh. */
        @NotNull
        private Duration launchesTtl = Duration.ofMinutes(30);

        /** How long a failed refresh may keep serving the previous launch list. */
        @NotNull
        private Duration launchesStale = Duration.ofHours(6);

        /** How long the GOES X-ray half of {@code /api/solar-activity} stays fresh. */
        @NotNull
        private Duration solarXrayTtl = Duration.ofMinutes(10);

        /** How long a failed X-ray refresh may keep serving the previous series. */
        @NotNull
        private Duration solarXrayStale = Duration.ofHours(6);

        /** How long the monthly sunspot number stays fresh. */
        @NotNull
        private Duration solarSunspotTtl = Duration.ofHours(12);

        /** How long a failed sunspot refresh may keep serving the previous month. */
        @NotNull
        private Duration solarSunspotStale = Duration.ofHours(48);

        /** How long a DONKI CME lookup stays fresh. Unused when {@link #nasaApiKey} is blank. */
        @NotNull
        private Duration solarCmeTtl = Duration.ofHours(3);

        /** How long a failed DONKI refresh may keep serving the previous CME. */
        @NotNull
        private Duration solarCmeStale = Duration.ofHours(24);

        /**
         * Optional NASA API key for DONKI. Blank skips CME lookups entirely.
         * Never committed; supplied on the NAS. There is no DEMO_KEY fallback.
         */
        private String nasaApiKey = "";

        /**
         * How long station elements stay fresh. Two hours matches CelesTrak's request to
         * pull a GP set at most once in that window.
         */
        @NotNull
        private Duration satelliteElementsTtl = Duration.ofHours(2);

        /** How long a failed refresh may keep serving the previous station elements. */
        @NotNull
        private Duration satelliteElementsStale = Duration.ofHours(24);

        /** How long {@code /api/asteroids} is fresh before a background refresh. */
        @NotNull
        private Duration asteroidsTtl = Duration.ofHours(12);

        /** How long a failed refresh may keep serving the previous close-approach list. */
        @NotNull
        private Duration asteroidsStale = Duration.ofHours(48);

        /** How long {@code /api/comets} is fresh before a background refresh. */
        @NotNull
        private Duration cometsTtl = Duration.ofHours(6);

        /** How long a failed refresh may keep serving the previous comet list. */
        @NotNull
        private Duration cometsStale = Duration.ofHours(48);

        /** Selection for {@code /api/comets}. {@code maxMag} is {@code app.feeds.comets.max-mag}. */
        @Valid
        private final Comets comets = new Comets();

        public boolean isEnabled() {
            return enabled;
        }

        public void setEnabled(boolean enabled) {
            this.enabled = enabled;
        }

        public Duration getSpaceWeatherTtl() {
            return spaceWeatherTtl;
        }

        public void setSpaceWeatherTtl(Duration spaceWeatherTtl) {
            this.spaceWeatherTtl = spaceWeatherTtl;
        }

        public Duration getSpaceWeatherStale() {
            return spaceWeatherStale;
        }

        public void setSpaceWeatherStale(Duration spaceWeatherStale) {
            this.spaceWeatherStale = spaceWeatherStale;
        }

        public Duration getAuroraOvalTtl() {
            return auroraOvalTtl;
        }

        public void setAuroraOvalTtl(Duration auroraOvalTtl) {
            this.auroraOvalTtl = auroraOvalTtl;
        }

        public Duration getAuroraOvalStale() {
            return auroraOvalStale;
        }

        public void setAuroraOvalStale(Duration auroraOvalStale) {
            this.auroraOvalStale = auroraOvalStale;
        }

        public Duration getLaunchesTtl() {
            return launchesTtl;
        }

        public void setLaunchesTtl(Duration launchesTtl) {
            this.launchesTtl = launchesTtl;
        }

        public Duration getLaunchesStale() {
            return launchesStale;
        }

        public void setLaunchesStale(Duration launchesStale) {
            this.launchesStale = launchesStale;
        }

        public Duration getSolarXrayTtl() {
            return solarXrayTtl;
        }

        public void setSolarXrayTtl(Duration solarXrayTtl) {
            this.solarXrayTtl = solarXrayTtl;
        }

        public Duration getSolarXrayStale() {
            return solarXrayStale;
        }

        public void setSolarXrayStale(Duration solarXrayStale) {
            this.solarXrayStale = solarXrayStale;
        }

        public Duration getSolarSunspotTtl() {
            return solarSunspotTtl;
        }

        public void setSolarSunspotTtl(Duration solarSunspotTtl) {
            this.solarSunspotTtl = solarSunspotTtl;
        }

        public Duration getSolarSunspotStale() {
            return solarSunspotStale;
        }

        public void setSolarSunspotStale(Duration solarSunspotStale) {
            this.solarSunspotStale = solarSunspotStale;
        }

        public Duration getSolarCmeTtl() {
            return solarCmeTtl;
        }

        public void setSolarCmeTtl(Duration solarCmeTtl) {
            this.solarCmeTtl = solarCmeTtl;
        }

        public Duration getSolarCmeStale() {
            return solarCmeStale;
        }

        public void setSolarCmeStale(Duration solarCmeStale) {
            this.solarCmeStale = solarCmeStale;
        }

        public String getNasaApiKey() {
            return nasaApiKey;
        }

        public void setNasaApiKey(String nasaApiKey) {
            this.nasaApiKey = nasaApiKey;
        }

        public Duration getSatelliteElementsTtl() {
            return satelliteElementsTtl;
        }

        public void setSatelliteElementsTtl(Duration satelliteElementsTtl) {
            this.satelliteElementsTtl = satelliteElementsTtl;
        }

        public Duration getSatelliteElementsStale() {
            return satelliteElementsStale;
        }

        public void setSatelliteElementsStale(Duration satelliteElementsStale) {
            this.satelliteElementsStale = satelliteElementsStale;
        }

        public Duration getAsteroidsTtl() {
            return asteroidsTtl;
        }

        public void setAsteroidsTtl(Duration asteroidsTtl) {
            this.asteroidsTtl = asteroidsTtl;
        }

        public Duration getAsteroidsStale() {
            return asteroidsStale;
        }

        public void setAsteroidsStale(Duration asteroidsStale) {
            this.asteroidsStale = asteroidsStale;
        }

        public Duration getCometsTtl() {
            return cometsTtl;
        }

        public void setCometsTtl(Duration cometsTtl) {
            this.cometsTtl = cometsTtl;
        }

        public Duration getCometsStale() {
            return cometsStale;
        }

        public void setCometsStale(Duration cometsStale) {
            this.cometsStale = cometsStale;
        }

        public Comets getComets() {
            return comets;
        }

        /** Bright-comet cutoff. An upcoming return fainter than {@code maxMag} is left off the card. */
        public static class Comets {
            @DecimalMin("0.0")
            @DecimalMax("30.0")
            private double maxMag = 10.0;

            public double getMaxMag() {
                return maxMag;
            }

            public void setMaxMag(double maxMag) {
                this.maxMag = maxMag;
            }
        }
    }

    /**
     * Caps for anonymous displays. Virtual displays count towards both caps.
     * Bound from {@code app.devices.*} ({@code APP_DEVICES_*}).
     */
    public static class Devices {
        @Min(1)
        private int maxPerOwner = 20;
        @Min(1)
        private int maxVirtualPerOwner = 8;
        @Min(1)
        private int virtualIdleDays = 30;
        @Min(1)
        private int pairStartsPerIp = 8;
        @Min(1)
        private int claimAttempts = 20;

        public int getMaxPerOwner() {
            return maxPerOwner;
        }

        public void setMaxPerOwner(int maxPerOwner) {
            this.maxPerOwner = maxPerOwner;
        }

        public int getMaxVirtualPerOwner() {
            return maxVirtualPerOwner;
        }

        public void setMaxVirtualPerOwner(int maxVirtualPerOwner) {
            this.maxVirtualPerOwner = maxVirtualPerOwner;
        }

        public int getVirtualIdleDays() {
            return virtualIdleDays;
        }

        public void setVirtualIdleDays(int virtualIdleDays) {
            this.virtualIdleDays = virtualIdleDays;
        }

        public int getPairStartsPerIp() {
            return pairStartsPerIp;
        }

        public void setPairStartsPerIp(int pairStartsPerIp) {
            this.pairStartsPerIp = pairStartsPerIp;
        }

        public int getClaimAttempts() {
            return claimAttempts;
        }

        public void setClaimAttempts(int claimAttempts) {
            this.claimAttempts = claimAttempts;
        }
    }
}

