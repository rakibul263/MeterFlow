package com.meterflow.shared.config;

import jakarta.annotation.PostConstruct;
import org.springframework.context.annotation.Configuration;
import org.springframework.transaction.annotation.EnableTransactionManagement;

import java.util.TimeZone;

/**
 * Enforces deterministic UTC JVM timezone alignment matching PostgreSQL TIMESTAMPTZ storage rules.
 */
@Configuration
@EnableTransactionManagement
public class JpaUtcConfig {

    private final MeterFlowDatabaseProperties databaseProperties;

    public JpaUtcConfig(MeterFlowDatabaseProperties databaseProperties) {
        this.databaseProperties = databaseProperties;
    }

    @PostConstruct
    void enforceUtcTimezone() {
        TimeZone.setDefault(TimeZone.getTimeZone(databaseProperties.timezone()));
    }
}
