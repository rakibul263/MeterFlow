@org.springframework.modulith.ApplicationModule(
        displayName = "Webhooks",
        allowedDependencies = {
                "shared::exception",
                "shared::api",
                "shared::domain",
                "customer::api",
                "invoicing::api",
                "payments::api",
                "livespend::api"
        }
)
package com.meterflow.webhook;
