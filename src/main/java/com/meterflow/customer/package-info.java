@org.springframework.modulith.ApplicationModule(
        displayName = "Customer",
        allowedDependencies = {"shared::exception", "shared::api", "identity::api"}
)
package com.meterflow.customer;
