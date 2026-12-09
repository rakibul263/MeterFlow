@org.springframework.modulith.ApplicationModule(
        displayName = "Invoicing",
        allowedDependencies = {
                "shared::exception",
                "shared::api",
                "shared::domain",
                "customer::api",
                "catalogue::api",
                "metering::api",
                "subscription::api"
        }
)
package com.meterflow.invoicing;
