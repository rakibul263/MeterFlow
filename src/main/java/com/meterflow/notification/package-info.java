@org.springframework.modulith.ApplicationModule(
        displayName = "Notifications",
        allowedDependencies = {
                "shared::exception",
                "shared::api",
                "shared::domain",
                "customer::api",
                "metering::api",
                "subscription::api",
                "invoicing::api",
                "payments::api",
                "livespend::api"
        }
)
package com.meterflow.notification;
