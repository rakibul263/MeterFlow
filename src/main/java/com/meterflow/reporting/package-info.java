@org.springframework.modulith.ApplicationModule(
        displayName = "Reporting",
        allowedDependencies = {
                "shared::exception",
                "shared::api",
                "shared::domain",
                "identity::api",
                "customer::api",
                "catalogue::api",
                "metering::api",
                "subscription::api",
                "invoicing::api",
                "credits::api",
                "livespend::api",
                "payments::api",
                "notification::api",
                "webhook::api",
                "simulation::api"
        }
)
package com.meterflow.reporting;