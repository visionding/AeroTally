package com.aerotally.flightplan.calc;

/**
 * Input/data validation failure. field maps to the user-facing request field for 400 details[].
 */
public class CalculationValidationException extends RuntimeException {

    private final String field;

    public CalculationValidationException(String field, String message) {
        super(message);
        this.field = field;
    }

    public String field() {
        return field;
    }
}
