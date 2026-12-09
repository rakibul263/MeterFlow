package com.meterflow.shared.config;

import com.meterflow.shared.api.ClockProvider;
import org.springframework.stereotype.Component;

import java.time.Instant;

/**
 * Default production UTC clock backed by {@link Instant#now()}.
 */
@Component
public class SystemClockProvider implements ClockProvider {

    @Override
    public Instant now() {
        return Instant.now();
    }
}
