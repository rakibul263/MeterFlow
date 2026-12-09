@org.springframework.modulith.ApplicationModule(
        displayName = "Metering",
        allowedDependencies = {"shared::exception", "shared::api", "customer::api"}
)
package com.meterflow.metering;
