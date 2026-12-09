@org.springframework.modulith.ApplicationModule(
        displayName = "Payments and Dunning",
        allowedDependencies = {
                "shared::exception",
                "shared::api",
                "shared::domain",
                "customer::api",
                "subscription::api",
                "invoicing::api",
                "credits::api"
        }
)
package com.meterflow.payments;
