@org.springframework.modulith.ApplicationModule(
        displayName = "Catalogue and Pricing",
        allowedDependencies = {
                "shared::api",
                "shared::domain",
                "shared::exception",
                "customer::api",
                "metering::api"
        }
)
package com.meterflow.catalogue;
