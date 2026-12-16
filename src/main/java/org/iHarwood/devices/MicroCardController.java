package org.iHarwood.devices;

import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import java.time.Duration;
import java.util.List;
import java.util.Map;

/**
 * Public micro-card JSON for the compact dashboard and, later, embeds.
 * The same payloads are returned inside a device session.
 */
@RestController
@ConditionalOnWebApplication
public class MicroCardController {

    static final Duration CACHE = Duration.ofSeconds(30);

    private final MicroCardBuilder cards;

    public MicroCardController(MicroCardBuilder cards) {
        this.cards = cards;
    }

    @GetMapping(value = "/api/micro-cards", produces = "application/json")
    public ResponseEntity<List<Map<String, Object>>> all() {
        return ResponseEntity.ok().cacheControl(CacheControl.maxAge(CACHE).cachePublic()).body(cards.buildAll());
    }

    @GetMapping(value = "/api/micro-cards/{card}", produces = "application/json")
    public ResponseEntity<Map<String, Object>> one(@PathVariable("card") String card) {
        if (!cards.known(card)) throw new DeviceException(404, "unknown_card");
        return ResponseEntity.ok().cacheControl(CacheControl.maxAge(CACHE).cachePublic()).body(cards.build(card));
    }
}
