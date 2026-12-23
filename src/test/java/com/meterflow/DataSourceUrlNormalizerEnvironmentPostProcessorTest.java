package com.meterflow;

import com.meterflow.shared.config.DataSourceUrlNormalizerEnvironmentPostProcessor;
import org.junit.jupiter.api.Test;
import org.springframework.boot.SpringApplication;
import org.springframework.core.env.MapPropertySource;
import org.springframework.mock.env.MockEnvironment;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class DataSourceUrlNormalizerEnvironmentPostProcessorTest {

    private final DataSourceUrlNormalizerEnvironmentPostProcessor processor =
            new DataSourceUrlNormalizerEnvironmentPostProcessor();

    @Test
    void convertsNeonPostgresqlUriWithCredentialsToCleanJdbcUrl() {
        MockEnvironment env = new MockEnvironment();
        env.setProperty(
                "SPRING_DATASOURCE_URL",
                "postgresql://neondb_owner:secretPass123@ep-delicate-thunder.us-east-2.aws.neon.tech/neondb?sslmode=require&channel_binding=require"
        );

        processor.postProcessEnvironment(env, new SpringApplication(MeterFlowApplication.class));

        assertThat(env.getProperty("spring.datasource.url"))
                .isEqualTo("jdbc:postgresql://ep-delicate-thunder.us-east-2.aws.neon.tech/neondb?sslmode=require&channelBinding=require");
        assertThat(env.getProperty("spring.datasource.username")).isEqualTo("neondb_owner");
        assertThat(env.getProperty("spring.datasource.password")).isEqualTo("secretPass123");
    }

    @Test
    void preservesExplicitUsernameAndPasswordWhenDatabaseUrlUsed() {
        MockEnvironment env = new MockEnvironment();
        env.setProperty("DATABASE_URL", "postgres://ignored:ignoredpw@db.example.com:5432/meterflow?sslmode=require");
        env.setProperty("SPRING_DATASOURCE_USERNAME", "explicit_user");
        env.setProperty("SPRING_DATASOURCE_PASSWORD", "explicit_pw");

        processor.postProcessEnvironment(env, new SpringApplication(MeterFlowApplication.class));

        assertThat(env.getProperty("spring.datasource.url"))
                .isEqualTo("jdbc:postgresql://db.example.com:5432/meterflow?sslmode=require");
        assertThat(env.getProperty("spring.datasource.username")).isNull();
        assertThat(env.getProperty("spring.datasource.password")).isNull();
    }

    @Test
    void leavesCleanJdbcUrlUntouchedAndMapsRedisUrlFallback() {
        MockEnvironment env = new MockEnvironment();
        env.getPropertySources().addFirst(new MapPropertySource("yml", Map.of(
                "spring.datasource.url", "jdbc:postgresql://ep-host.neon.tech:5432/neondb?sslmode=require"
        )));
        env.setProperty("REDIS_URL", "rediss://default:tok@upstash.io:6379");

        processor.postProcessEnvironment(env, new SpringApplication(MeterFlowApplication.class));

        assertThat(env.getProperty("spring.datasource.url"))
                .isEqualTo("jdbc:postgresql://ep-host.neon.tech:5432/neondb?sslmode=require");
        assertThat(env.getProperty("spring.data.redis.url"))
                .isEqualTo("rediss://default:tok@upstash.io:6379");
    }

    @Test
    void disablesOptionalRedisCachesAndHealthWhenRedisIsDisabled() {
        MockEnvironment env = new MockEnvironment();
        env.setProperty("METERFLOW_REDIS_ENABLED", "false");

        processor.postProcessEnvironment(env, new SpringApplication(MeterFlowApplication.class));

        assertThat(env.getProperty("management.health.redis.enabled")).isEqualTo("false");
        assertThat(env.getProperty("meterflow.livespend.cache-enabled")).isEqualTo("false");
        assertThat(env.getProperty("meterflow.aggregation.cache-enabled")).isEqualTo("false");
        assertThat(env.getProperty("meterflow.pricing.cache-enabled")).isEqualTo("false");
    }
}
