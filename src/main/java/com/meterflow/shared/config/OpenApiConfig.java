package com.meterflow.shared.config;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.security.SecurityScheme;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Configures baseline OpenAPI 3.1 contract metadata without enabling premature business endpoints.
 */
@Configuration
public class OpenApiConfig {

    @Bean
    public OpenAPI meterFlowOpenApi() {
        return new OpenAPI()
                .info(new Info()
                        .title("MeterFlow Usage-Based Billing API")
                        .description("Enterprise usage-based billing platform modular monolith API foundation.")
                        .version("v1"))
                .components(new Components()
                        .addSecuritySchemes("BearerAuth", new SecurityScheme()
                                .type(SecurityScheme.Type.HTTP)
                                .scheme("bearer")
                                .bearerFormat("JWT"))
                        .addSecuritySchemes("ApiKeyAuth", new SecurityScheme()
                                .type(SecurityScheme.Type.APIKEY)
                                .in(SecurityScheme.In.HEADER)
                                .name("X-API-Key")));
    }
}
