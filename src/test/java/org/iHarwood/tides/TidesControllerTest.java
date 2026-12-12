package org.iHarwood.tides;

import org.iHarwood.MoonPhaseModule.TidalMechanics;
import org.junit.jupiter.api.Test;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;

import java.time.ZonedDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TidesControllerTest {

    @Test
    void tidesIsAGetOnTheApi() throws Exception {
        GetMapping mapping = TidesController.class.getMethod("tides").getAnnotation(GetMapping.class);
        assertEquals(List.of("/api/tides"), List.of(mapping.value()));
        assertEquals(List.of("application/json"), List.of(mapping.produces()));
    }

    @Test
    void responseIsACachedLunarMonth() {
        ResponseEntity<TidalMechanics.Report> response =
                new TidesController().response(ZonedDateTime.parse("2026-06-15T12:00:00Z"));
        assertEquals(200, response.getStatusCode().value());
        String cache = response.getHeaders().getCacheControl();
        assertNotNull(cache);
        assertTrue(cache.contains("max-age=600"), cache);
        TidalMechanics.Report body = response.getBody();
        assertNotNull(body);
        assertEquals(TidalMechanics.SAMPLE_COUNT, body.samples().size());
        assertEquals("2026-06-15T12:00:00Z", body.calculatedAt());
    }
}
