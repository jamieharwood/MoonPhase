package org.iHarwood.tides;

import org.iHarwood.MoonPhaseModule.TidalMechanics;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Duration;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;

/**
 * Calculated Earth–Moon equilibrium tide for the dashboard card.
 * Read-only: it does not refresh the snapshot, write history, or push to Awtrix.
 */
@RestController
@ConditionalOnWebApplication
public class TidesController {

    /** The curve moves slowly; a shared cache may keep it for ten minutes. */
    static final Duration CACHE = Duration.ofMinutes(10);

    @GetMapping(value = "/api/tides", produces = "application/json")
    public ResponseEntity<TidalMechanics.Report> tides() {
        return response(ZonedDateTime.now(ZoneOffset.UTC));
    }

    ResponseEntity<TidalMechanics.Report> response(ZonedDateTime when) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.maxAge(CACHE).cachePublic())
                .body(TidalMechanics.report(when));
    }
}
