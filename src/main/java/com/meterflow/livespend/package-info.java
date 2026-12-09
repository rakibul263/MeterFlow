@org.springframework.modulith.ApplicationModule(
        displayName = "Live Spend and Budgets",
        allowedDependencies = {
                "shared::exception",
                "shared::api",
                "shared::domain",
                "customer::api",
                "metering::api",
                "catalogue::api",
                "subscription::api",
                "invoicing::api",
                "credits::api"
        }
)
package com.meterflow.livespend;
