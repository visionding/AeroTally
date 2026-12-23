package com.aerotally.flightplan.calc;

/**
 * Wind is the direction it blows FROM, in degrees true, and speed in knots.
 */
public record Wind(int directionDeg, int speedKt) {

    public static final Wind CALM = new Wind(0, 0);

    public Wind {
        if (directionDeg < 0 || directionDeg > 359) {
            throw new IllegalArgumentException("wind direction must be 0..359");
        }
        if (speedKt < 0) {
            throw new IllegalArgumentException("wind speed must be >= 0");
        }
    }
}
