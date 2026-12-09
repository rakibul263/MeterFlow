@org.springframework.modulith.ApplicationModule(
        displayName = "Simulation",
        allowedDependencies = {
                "shared::exception",
                "shared::api",
                "shared::domain",
                "customer::api",
                "catalogue::api",
                "metering::api",
                "subscription::api",
                "invoicing::api"
        }
)
package com.meterflow.simulation;
