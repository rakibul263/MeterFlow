package com.meterflow.qa1;

import java.math.BigDecimal;
import java.util.List;

/**
 * Phase 13 QA1 dataset definition. This is the single source of truth shared by
 * the deterministic dataset generator and the independent reference calculator.
 * It intentionally contains NO imports from MeterFlow production code.
 */
public final class Qa1PricingSpec {

    public static final long DEFAULT_SEED = 20261209L;

    // -------- customers --------
    public static final int TOTAL_CUSTOMERS = 40;
    public static final int BDT_CUSTOMERS = 30;   // customers[0..29] on MIXED_BDT
    public static final int USD_CUSTOMERS = 10;   // customers[30..39] on TIERED_USD

    // -------- metrics --------
    public static final String METRIC_API = "QA1_API_CALLS";
    public static final String METRIC_STORAGE = "QA1_STORAGE_MB";

    // -------- plan A: MIXED_BDT (BDT) --------
    public static final String PLAN_A_FLAT_AMOUNT = "300.00";
    public static final String PLAN_A_UNIT_PRICE = "0.10";          // PER_UNIT on API
    public static final String PLAN_A_API_ALLOWANCE = "1000";      // MONTHLY free units on PER_UNIT component
    public static final String PLAN_A_PACKAGE_SIZE = "1000";
    public static final String PLAN_A_PACKAGE_PRICE = "25.00";     // PACKAGE CEILING on API
    // GRADUATED tiers on STORAGE: [0,100)@0.05, [100,500)@0.03, [500,inf)@0.01
    public static final List<Tier> PLAN_A_STORAGE_TIERS = List.of(
            new Tier(1, "0", "100", "0.05"),
            new Tier(2, "100", "500", "0.03"),
            new Tier(3, "500", null, "0.01")
    );
    public static final String PLAN_A_SEAT_PRICE = "50.00";
    public static final int PLAN_A_SEATS = 3;
    public static final String PLAN_A_MIN_COMMITMENT = "1000.00"; // plan-level, BDT

    // -------- plan B: TIERED_USD (USD) --------
    public static final String PLAN_B_FLAT_AMOUNT = "20.00";
    public static final List<Tier> PLAN_B_VOLUME_TIERS = List.of(  // VOLUME tier on API
            new Tier(1, "0", "10000", "0.02"),
            new Tier(2, "10000", "50000", "0.015"),
            new Tier(3, "50000", null, "0.01")
    );

    // -------- tax --------
    public static final String TAX_RATE_PERCENT = "15.0"; // EXCLUSIVE, applies to ALL

    public record Tier(int index, String lowerBound, String upperBound, String unitPrice) {
        public BigDecimal lower() { return new BigDecimal(lowerBound); }
        public BigDecimal upper() { return upperBound == null ? null : new BigDecimal(upperBound); }
        public BigDecimal price() { return new BigDecimal(unitPrice); }
    }

    private Qa1PricingSpec() {
    }
}
