package com.meterflow;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

/**
 * MeterFlow modular monolith entry point.
 * Business capabilities live in isolated Spring Modulith modules under {@code com.meterflow.*}.
 */
@SpringBootApplication
@ConfigurationPropertiesScan
public class MeterFlowApplication {

    public static void main(String[] args) {
        SpringApplication.run(MeterFlowApplication.class, args);
    }
}
