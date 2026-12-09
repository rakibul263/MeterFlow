package com.meterflow.catalogue.api;

/**
 * Canonical built-in charge strategy identifiers registered by default in ChargeCalculatorRegistry.
 * Custom strategies define their own distinct upper-snake-case identifier strings via {@link ChargeCalculator}.
 */
public final class BuiltInChargeTypes {

    public static final String FLAT_FEE = "FLAT_FEE";
    public static final String PER_UNIT = "PER_UNIT";
    public static final String GRADUATED_TIER = "GRADUATED_TIER";
    public static final String VOLUME_TIER = "VOLUME_TIER";
    public static final String PACKAGE = "PACKAGE";
    public static final String PER_SEAT = "PER_SEAT";

    private BuiltInChargeTypes() {
    }
}
