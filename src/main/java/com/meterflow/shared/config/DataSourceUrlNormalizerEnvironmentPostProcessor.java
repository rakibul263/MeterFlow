package com.meterflow.shared.config;

import org.springframework.boot.EnvironmentPostProcessor;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.context.config.ConfigDataEnvironmentPostProcessor;
import org.springframework.core.Ordered;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;
import org.springframework.util.StringUtils;

import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Normalizes cloud-provider PostgreSQL URIs ({@code postgres://} / {@code postgresql://} or
 * embedded {@code user:password@} JDBC URLs) and {@code REDIS_URL} into Spring Boot's
 * standard datasource/redis properties before DataSource or Flyway initialization.
 */
public class DataSourceUrlNormalizerEnvironmentPostProcessor implements EnvironmentPostProcessor, Ordered {

    static final String PROPERTY_SOURCE_NAME = "meterflowCloudUrlNormalizer";

    @Override
    public int getOrder() {
        return ConfigDataEnvironmentPostProcessor.ORDER + 1;
    }

    @Override
    public void postProcessEnvironment(ConfigurableEnvironment environment, SpringApplication application) {
        Map<String, Object> overrides = new LinkedHashMap<>();

        normalizePostgres(environment, overrides);
        normalizeRedis(environment, overrides);

        if (!overrides.isEmpty()) {
            environment.getPropertySources().addFirst(new MapPropertySource(PROPERTY_SOURCE_NAME, overrides));
        }
    }

    private void normalizePostgres(ConfigurableEnvironment env, Map<String, Object> overrides) {
        String rawUrl = firstNonBlank(
                safeGet(env, "SPRING_DATASOURCE_URL"),
                safeGet(env, "spring.datasource.url"),
                safeGet(env, "DATABASE_URL")
        );
        if (!StringUtils.hasText(rawUrl)) {
            return;
        }

        String trimmed = rawUrl.trim();
        boolean isLibpqScheme = trimmed.startsWith("postgresql://") || trimmed.startsWith("postgres://");
        boolean isJdbcWithCredentials = trimmed.startsWith("jdbc:postgresql://")
                && hasAuthorityCredentials(trimmed.substring("jdbc:".length()));

        if (!isLibpqScheme && !isJdbcWithCredentials) {
            return;
        }

        String withoutJdbc = trimmed.startsWith("jdbc:") ? trimmed.substring("jdbc:".length()) : trimmed;
        String parseable = withoutJdbc.startsWith("postgres://")
                ? "postgresql://" + withoutJdbc.substring("postgres://".length())
                : withoutJdbc;

        URI uri = URI.create(parseable);
        if (!StringUtils.hasText(uri.getHost())) {
            return;
        }

        StringBuilder jdbc = new StringBuilder("jdbc:postgresql://").append(uri.getHost());
        if (uri.getPort() != -1) {
            jdbc.append(':').append(uri.getPort());
        }
        if (StringUtils.hasText(uri.getRawPath())) {
            jdbc.append(uri.getRawPath());
        }
        if (StringUtils.hasText(uri.getRawQuery())) {
            String normalizedQuery = uri.getRawQuery().replace("channel_binding=", "channelBinding=");
            jdbc.append('?').append(normalizedQuery);
        }

        overrides.put("spring.datasource.url", jdbc.toString());

        String userInfo = uri.getRawUserInfo();
        if (StringUtils.hasText(userInfo)) {
            int colon = userInfo.indexOf(':');
            String parsedUser = decode(colon >= 0 ? userInfo.substring(0, colon) : userInfo);
            String parsedPass = colon >= 0 ? decode(userInfo.substring(colon + 1)) : null;

            String existingUser = firstNonBlank(
                    safeGet(env, "SPRING_DATASOURCE_USERNAME"),
                    safeGet(env, "spring.datasource.username")
            );
            String existingPass = firstNonBlank(
                    safeGet(env, "SPRING_DATASOURCE_PASSWORD"),
                    safeGet(env, "spring.datasource.password")
            );

            if (!StringUtils.hasText(existingUser) && StringUtils.hasText(parsedUser)) {
                overrides.put("spring.datasource.username", parsedUser);
            }
            if (!StringUtils.hasText(existingPass) && parsedPass != null) {
                overrides.put("spring.datasource.password", parsedPass);
            }
        }
    }

    private void normalizeRedis(ConfigurableEnvironment env, Map<String, Object> overrides) {
        String redisEnabled = firstNonBlank(
                safeGet(env, "METERFLOW_REDIS_ENABLED"),
                safeGet(env, "meterflow.redis.enabled")
        );
        if ("false".equalsIgnoreCase(redisEnabled)) {
            overrides.put("management.health.redis.enabled", false);
            overrides.put("meterflow.livespend.cache-enabled", false);
            overrides.put("meterflow.aggregation.cache-enabled", false);
            overrides.put("meterflow.pricing.cache-enabled", false);
            return;
        }
        String existingRedisUrl = firstNonBlank(
                safeGet(env, "SPRING_DATA_REDIS_URL"),
                safeGet(env, "spring.data.redis.url")
        );
        if (StringUtils.hasText(existingRedisUrl)) {
            return;
        }
        String fallbackRedisUrl = safeGet(env, "REDIS_URL");
        if (StringUtils.hasText(fallbackRedisUrl)) {
            overrides.put("spring.data.redis.url", fallbackRedisUrl.trim());
        }
    }

    private static boolean hasAuthorityCredentials(String uriWithoutJdbc) {
        int schemeEnd = uriWithoutJdbc.indexOf("://");
        if (schemeEnd < 0) {
            return false;
        }
        int authorityStart = schemeEnd + 3;
        int pathStart = uriWithoutJdbc.indexOf('/', authorityStart);
        String authority = pathStart >= 0
                ? uriWithoutJdbc.substring(authorityStart, pathStart)
                : uriWithoutJdbc.substring(authorityStart);
        return authority.contains("@");
    }

    private static String safeGet(ConfigurableEnvironment env, String key) {
        try {
            return env.getProperty(key);
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }

    private static String firstNonBlank(String... values) {
        for (String value : values) {
            if (StringUtils.hasText(value)) {
                return value.trim();
            }
        }
        return null;
    }

    private static String decode(String value) {
        return URLDecoder.decode(value, StandardCharsets.UTF_8);
    }
}
