package com.meterflow.identity.application;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

/**
 * Configures BCrypt password hashing with configurable work factor.
 */
@Configuration
public class IdentitySecurityConfig {

    @Bean
    public PasswordEncoder passwordEncoder(MeterFlowAuthProperties authProperties) {
        return new BCryptPasswordEncoder(authProperties.bcryptStrength());
    }
}
