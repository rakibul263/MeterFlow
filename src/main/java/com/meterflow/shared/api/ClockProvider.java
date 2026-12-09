package com.meterflow.shared.api;

import java.time.Instant;

/**
 * Deterministic UTC clock abstraction enabling time-controlled security and billing tests.
 */
public interface ClockProvider {

    Instant now();
}
