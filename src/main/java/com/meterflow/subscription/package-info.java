@org.springframework.modulith.ApplicationModule(
        displayName = "Subscription",
        allowedDependencies = {
                "shared::exception",
                "shared::domain",
                "shared::api",
                "customer::api",
                "catalogue::api",
                "metering::api"
        }
)
package com.meterflow.subscription;
