package com.aerotally.flightplan.calc;

/**
 * Demo-grade spherical geometry helpers (R = 3440.065 NM). Not for navigation.
 */
final class GeoMath {

    static final double EARTH_RADIUS_NM = 3440.065d;

    private GeoMath() {
    }

    static double distanceNm(Coordinates from, Coordinates to) {
        double lat1 = Math.toRadians(from.lat().doubleValue());
        double lat2 = Math.toRadians(to.lat().doubleValue());
        double deltaLat = lat2 - lat1;
        double deltaLon = Math.toRadians(to.lon().doubleValue() - from.lon().doubleValue());
        double a = Math.pow(Math.sin(deltaLat / 2), 2)
                + Math.cos(lat1) * Math.cos(lat2) * Math.pow(Math.sin(deltaLon / 2), 2);
        return 2 * EARTH_RADIUS_NM * Math.asin(Math.sqrt(Math.min(1.0d, a)));
    }

    static double initialCourseDeg(Coordinates from, Coordinates to) {
        double lat1 = Math.toRadians(from.lat().doubleValue());
        double lat2 = Math.toRadians(to.lat().doubleValue());
        double deltaLon = Math.toRadians(to.lon().doubleValue() - from.lon().doubleValue());
        if (lat1 == lat2 && deltaLon == 0.0d) {
            return 0.0d;
        }
        double y = Math.sin(deltaLon) * Math.cos(lat2);
        double x = Math.cos(lat1) * Math.sin(lat2)
                - Math.sin(lat1) * Math.cos(lat2) * Math.cos(deltaLon);
        double bearing = Math.toDegrees(Math.atan2(y, x));
        return (bearing % 360.0d + 360.0d) % 360.0d;
    }
}
