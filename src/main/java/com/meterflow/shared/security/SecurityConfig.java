package com.meterflow.shared.security;

import com.meterflow.shared.config.MeterFlowSecurityProperties;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.HeadersConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.security.web.csrf.HttpSessionCsrfTokenRepository;
import org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter;
import org.springframework.security.web.savedrequest.HttpSessionRequestCache;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import java.util.List;

/**
 * Dual-channel Spring Security configuration preserving stateless Bearer JWT / API-key
 * REST endpoints alongside HttpOnly session + Synchronizer CSRF protection for the Thymeleaf UI.
 */
@Configuration
@EnableWebSecurity
@EnableMethodSecurity
public class SecurityConfig {

    private final MeterFlowSecurityProperties securityProperties;
    private final RestAuthenticationEntryPoint authenticationEntryPoint;
    private final RestAccessDeniedHandler accessDeniedHandler;
    private final JwtAuthenticationFilter jwtAuthenticationFilter;

    public SecurityConfig(
            MeterFlowSecurityProperties securityProperties,
            RestAuthenticationEntryPoint authenticationEntryPoint,
            RestAccessDeniedHandler accessDeniedHandler,
            JwtAuthenticationFilter jwtAuthenticationFilter
    ) {
        this.securityProperties = securityProperties;
        this.authenticationEntryPoint = authenticationEntryPoint;
        this.accessDeniedHandler = accessDeniedHandler;
        this.jwtAuthenticationFilter = jwtAuthenticationFilter;
    }

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        HttpSessionRequestCache htmlOnlyRequestCache = new HttpSessionRequestCache();
        htmlOnlyRequestCache.setRequestMatcher(request ->
                "GET".equalsIgnoreCase(request.getMethod())
                        && !isApiOrActuatorRequest(request)
                        && !isStaticOrAuthAsset(request.getRequestURI())
        );

        http
                .csrf(csrf -> csrf
                        .csrfTokenRepository(new HttpSessionCsrfTokenRepository())
                        .ignoringRequestMatchers(this::isStatelessApiRequestWithoutSession)
                )
                .cors(cors -> cors.configurationSource(corsConfigurationSource()))
                .sessionManagement(session -> session
                        .sessionCreationPolicy(SessionCreationPolicy.IF_REQUIRED)
                        .invalidSessionStrategy((request, response) -> {
                            if (isApiOrActuatorRequest(request)) {
                                response.setStatus(401);
                            } else {
                                response.sendRedirect("/session-expired");
                            }
                        })
                )
                .requestCache(cache -> cache.requestCache(htmlOnlyRequestCache))
                .httpBasic(httpBasic -> httpBasic.disable())
                .formLogin(form -> form.disable())
                .logout(logout -> logout.disable())
                .headers(headers -> headers
                        .frameOptions(HeadersConfigurer.FrameOptionsConfig::deny)
                        .contentTypeOptions(Customizer.withDefaults())
                        .referrerPolicy(referrer -> referrer
                                .policy(ReferrerPolicyHeaderWriter.ReferrerPolicy.STRICT_ORIGIN_WHEN_CROSS_ORIGIN))
                )
                .exceptionHandling(exceptions -> exceptions
                        .authenticationEntryPoint((request, response, authException) -> {
                            if (isApiOrActuatorRequest(request)) {
                                authenticationEntryPoint.commence(request, response, authException);
                            } else {
                                boolean expired = request.getRequestedSessionId() != null
                                        && !request.isRequestedSessionIdValid();
                                response.sendRedirect(expired ? "/session-expired" : "/login");
                            }
                        })
                        .accessDeniedHandler((request, response, accessDeniedException) -> {
                            if (isApiOrActuatorRequest(request)) {
                                accessDeniedHandler.handle(request, response, accessDeniedException);
                            } else {
                                response.sendRedirect("/forbidden");
                            }
                        })
                )
                .authorizeHttpRequests(auth -> {
                    auth.requestMatchers(
                            "/",
                            "/login",
                            "/register",
                            "/unauthorized",
                            "/forbidden",
                            "/session-expired",
                            "/error",
                            "/error/**",
                            "/css/**",
                            "/js/**",
                            "/favicon.ico",
                            "/actuator/health",
                            "/actuator/health/**"
                    ).permitAll();
                    auth.requestMatchers(HttpMethod.POST,
                            "/api/v1/auth/register",
                            "/api/v1/auth/login",
                            "/api/v1/auth/refresh",
                            "/api/v1/auth/logout"
                    ).permitAll();
                    if (securityProperties.swaggerEnabled()) {
                        auth.requestMatchers("/v3/api-docs/**", "/swagger-ui/**", "/swagger-ui.html").permitAll();
                    }
                    auth.requestMatchers("/actuator/**").authenticated();
                    auth.anyRequest().authenticated();
                })
                .addFilterBefore(jwtAuthenticationFilter, UsernamePasswordAuthenticationFilter.class);

        return http.build();
    }

    private boolean isStatelessApiRequestWithoutSession(HttpServletRequest request) {
        String uri = request.getRequestURI();
        if (uri != null && uri.startsWith("/api/v1/auth/")) {
            return true;
        }
        if (!isApiOrActuatorRequest(request)) {
            return false;
        }
        String authHeader = request.getHeader(HttpHeaders.AUTHORIZATION);
        if (authHeader != null && authHeader.startsWith("Bearer ")) {
            return true;
        }
        if (request.getHeader("X-API-Key") != null) {
            return true;
        }
        return request.getSession(false) == null;
    }

    private static boolean isApiOrActuatorRequest(HttpServletRequest request) {
        String uri = request.getRequestURI();
        return uri != null && (uri.startsWith("/api/") || uri.startsWith("/actuator/"));
    }

    private static boolean isStaticOrAuthAsset(String uri) {
        if (uri == null) {
            return true;
        }
        return uri.startsWith("/css/")
                || uri.startsWith("/js/")
                || uri.equals("/favicon.ico")
                || uri.equals("/login")
                || uri.equals("/register")
                || uri.equals("/unauthorized")
                || uri.equals("/forbidden")
                || uri.equals("/session-expired")
                || uri.startsWith("/error");
    }

    @Bean
    public CorsConfigurationSource corsConfigurationSource() {
        CorsConfiguration configuration = new CorsConfiguration();
        configuration.setAllowedOrigins(securityProperties.allowedCorsOrigins());
        configuration.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
        configuration.setAllowedHeaders(List.of(
                "Authorization",
                "Content-Type",
                "X-API-Key",
                "X-Organization-Id",
                "Idempotency-Key",
                "X-Correlation-Id",
                "X-CSRF-TOKEN"
        ));
        configuration.setExposedHeaders(List.of("X-Correlation-Id"));
        configuration.setAllowCredentials(false);
        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", configuration);
        return source;
    }
}
