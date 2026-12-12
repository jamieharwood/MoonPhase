package org.iHarwood.feeds;

import tools.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Orbital elements for the fixed station set (ISS, Tiangong, Hubble). {@code omm} is the
 * CelesTrak OMM object when that source answered; {@code line1} and {@code line2} are the
 * two-line set when the TLE fallback was used instead. Nothing here is part of the
 * astronomical snapshot.
 */
public record SatelliteElements(List<Satellite> satellites) {

    public SatelliteElements {
        satellites = List.copyOf(satellites);
    }

    /** Satellites in {@code ids} order, skipping any id this set does not contain. */
    public SatelliteElements select(List<Integer> ids) {
        Map<Integer, Satellite> byId = new LinkedHashMap<>();
        for (Satellite satellite : satellites) {
            byId.put(satellite.noradId(), satellite);
        }
        List<Satellite> picked = new ArrayList<>();
        for (Integer id : ids) {
            Satellite satellite = byId.get(id);
            if (satellite != null) {
                picked.add(satellite);
            }
        }
        return new SatelliteElements(picked);
    }

    /**
     * @param craft  stable key ({@code iss}, {@code tiangong}, {@code hubble})
     * @param source {@code celestrak} or {@code tle}
     * @param epoch  element epoch as an ISO-8601 instant, UTC
     */
    public record Satellite(
            int noradId,
            String craft,
            String name,
            String source,
            JsonNode omm,
            String line1,
            String line2,
            String epoch) {}
}
