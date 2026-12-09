@org.springframework.modulith.ApplicationModule(
        displayName = "Credits and Corrections",
        allowedDependencies = {
                "shared::exception",
                "shared::api",
                "shared::domain",
                "customer::api",
                "metering::api",
                "catalogue::api",
                "subscription::api",
                "invoicing::api"
        }
)
package com.meterflow.credits;
