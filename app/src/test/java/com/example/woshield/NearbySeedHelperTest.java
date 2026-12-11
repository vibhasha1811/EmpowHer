package com.example.woshield;

import org.junit.Test;

import java.util.HashSet;
import java.util.Map;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

public class NearbySeedHelperTest {

    private static double approximateDistanceMeters(double lat1, double lon1, double lat2, double lon2) {
        double earthRadiusMeters = 6371000.0;
        double dLat = Math.toRadians(lat2 - lat1);
        double dLon = Math.toRadians(lon2 - lon1);
        double a = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2))
                * Math.sin(dLon / 2) * Math.sin(dLon / 2);
        return 2 * earthRadiusMeters * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
    }

    @Test
    public void offsetCoordinates_movesByExpectedMeters() {
        double baseLat = 18.46225;
        double baseLon = 73.864972;
        double[] shifted = NearbySeedHelper.offsetCoordinates(baseLat, baseLon, 300, 400);

        double dist = approximateDistanceMeters(baseLat, baseLon, shifted[0], shifted[1]);
        assertTrue("Expected ~500m distance, got " + dist, dist > 480 && dist < 520);
    }

    @Test
    public void buildNearbySafePlaces_generatesFiveDistinctNearbyPlaces() {
        double centerLat = 28.6139;
        double centerLon = 77.2090;
        Map<String, SafePlace> places = NearbySeedHelper.buildNearbySafePlaces(centerLat, centerLon, 1700000000000L);

        assertEquals(5, places.size());
        Set<String> coords = new HashSet<>();
        for (SafePlace place : places.values()) {
            assertNotNull(place.getId());
            assertNotNull(place.getName());
            assertFalse(place.getName().trim().isEmpty());
            assertNotNull(place.getCategory());
            assertTrue(EmergencyMessageFormatter.hasValidCoordinates(place.getLatitude(), place.getLongitude()));
            double dist = approximateDistanceMeters(centerLat, centerLon, place.getLatitude(), place.getLongitude());
            assertTrue("Safe place should be within 1km of user: " + dist, dist >= 100 && dist <= 1000);
            assertTrue(coords.add(place.getLatitude() + "," + place.getLongitude()));
        }
    }

    @Test
    public void buildNearbyDangerZones_generatesApprovedAndPendingNearbyZones() {
        double centerLat = 18.46225;
        double centerLon = 73.864972;
        Map<String, Dataholder> zones = NearbySeedHelper.buildNearbyDangerZones(centerLat, centerLon);

        assertEquals(4, zones.size());
        int approvedCount = 0;
        int pendingCount = 0;
        for (Dataholder zone : zones.values()) {
            assertNotNull(zone.getEmail());
            assertNotNull(zone.getDescription());
            assertTrue(EmergencyMessageFormatter.hasValidCoordinates(zone.getLatitude(), zone.getLongitude()));
            double dist = approximateDistanceMeters(centerLat, centerLon, zone.getLatitude(), zone.getLongitude());
            assertTrue("Danger zone should be within 1km of user: " + dist, dist >= 100 && dist <= 1000);
            if ("approved".equals(zone.getStatus())) {
                approvedCount++;
            } else if ("pending".equals(zone.getStatus())) {
                pendingCount++;
            }
        }
        assertEquals(3, approvedCount);
        assertEquals(1, pendingCount);
    }
}
