package com.meterflow;

import com.meterflow.identity.application.MeterFlowAuthProperties;
import com.meterflow.livespend.application.MeterFlowLiveSpendProperties;
import com.meterflow.payments.application.MeterFlowPaymentProperties;
import com.meterflow.simulation.application.MeterFlowSimulationProperties;
import com.meterflow.webhook.application.MeterFlowWebhookProperties;
import com.meterflow.shared.config.MeterFlowDatabaseProperties;
import com.meterflow.identity.application.MeterFlowJwtProperties;
import com.meterflow.shared.config.MeterFlowObservabilityProperties;
import com.meterflow.shared.config.MeterFlowRedisProperties;
import com.meterflow.shared.config.MeterFlowSecurityProperties;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.config.YamlPropertiesFactoryBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.core.io.ClassPathResource;

import java.util.Properties;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies typed @ConfigurationProperties binding, fail-fast validation, and profile YAML safeguards.
 */
class ConfigurationPropertiesValidationTest {

    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withUserConfiguration(PropertiesTestConfig.class);

    @Test
    void validTypedPropertiesBindSuccessfully() {
        contextRunner
                .withPropertyValues(
                        "meterflow.database.timezone=UTC",
                        "meterflow.database.statement-timeout-ms=15000",
                        "meterflow.redis.enabled=true",
                        "meterflow.redis.default-ttl=PT120S",
                        "meterflow.redis.key-prefix=meterflow",
                        "meterflow.observability.correlation-header=X-Correlation-Id",
                        "meterflow.observability.include-error-details=false",
                        "meterflow.security.api-realm=MeterFlow",
                        "meterflow.security.swagger-enabled=false",
                        "meterflow.security.allowed-cors-origins[0]=https://billing.example.com"
                )
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context.getBean(MeterFlowDatabaseProperties.class).timezone()).isEqualTo("UTC");
                    assertThat(context.getBean(MeterFlowSecurityProperties.class).swaggerEnabled()).isFalse();
                });
    }

    @Test
    void missingMandatorySecurityCorsOriginsFailStartupValidation() {
        contextRunner
                .withPropertyValues(
                        "meterflow.database.timezone=UTC",
                        "meterflow.database.statement-timeout-ms=15000",
                        "meterflow.redis.enabled=true",
                        "meterflow.redis.default-ttl=PT120S",
                        "meterflow.redis.key-prefix=meterflow",
                        "meterflow.observability.correlation-header=X-Correlation-Id",
                        "meterflow.observability.include-error-details=false",
                        "meterflow.security.api-realm=MeterFlow",
                        "meterflow.security.swagger-enabled=false"
                )
                .run(context -> assertThat(context).hasFailed());
    }

    @Test
    void invalidDatabaseTimeoutFailsStartupValidation() {
        contextRunner
                .withPropertyValues(
                        "meterflow.database.timezone=UTC",
                        "meterflow.database.statement-timeout-ms=0",
                        "meterflow.redis.enabled=true",
                        "meterflow.redis.default-ttl=PT120S",
                        "meterflow.redis.key-prefix=meterflow",
                        "meterflow.observability.correlation-header=X-Correlation-Id",
                        "meterflow.security.api-realm=MeterFlow",
                        "meterflow.security.allowed-cors-origins[0]=http://localhost:8080"
                )
                .run(context -> assertThat(context).hasFailed());
    }

    @Test
    void prodProfileDisablesSwaggerAndEnablesStructuredJsonLogging() {
        YamlPropertiesFactoryBean yaml = new YamlPropertiesFactoryBean();
        yaml.setResources(new ClassPathResource("application-prod.yml"));
        Properties props = yaml.getObject();

        assertThat(props).isNotNull();
        assertThat(props.getProperty("springdoc.api-docs.enabled")).isEqualTo("false");
        assertThat(props.getProperty("springdoc.swagger-ui.enabled")).isEqualTo("false");
        assertThat(props.getProperty("meterflow.security.swagger-enabled")).isEqualTo("false");
        assertThat(props.getProperty("meterflow.observability.include-error-details")).isEqualTo("false");
        assertThat(props.getProperty("logging.structured.format.console")).isEqualTo("logstash");
        assertThat(props.getProperty("meterflow.security.jwt.secret")).isEqualTo("${METERFLOW_JWT_SECRET}");
    }

    @Test
    void shortJwtSecretFailsStartupValidation() {
        new ApplicationContextRunner()
                .withUserConfiguration(JwtPropertiesTestConfig.class)
                .withPropertyValues(
                        "meterflow.security.jwt.secret=too-short",
                        "meterflow.security.jwt.issuer=https://meterflow.dev",
                        "meterflow.security.jwt.audience=meterflow-api",
                        "meterflow.security.jwt.access-token-ttl=PT15M",
                        "meterflow.security.jwt.refresh-token-ttl=P7D",
                        "meterflow.security.auth.bcrypt-strength=12",
                        "meterflow.security.auth.rate-limit-enabled=true",
                        "meterflow.security.auth.rate-limit-max-attempts=20",
                        "meterflow.security.auth.rate-limit-window=PT1M"
                )
                .run(context -> assertThat(context).hasFailed());
    }

    @Test
    void liveSpendPropertiesBindValidlyAndRejectInvalidRefreshBatchSize() {
        new ApplicationContextRunner()
                .withUserConfiguration(LiveSpendPropertiesTestConfig.class)
                .withPropertyValues(
                        "meterflow.livespend.cache-enabled=true",
                        "meterflow.livespend.cache-ttl=PT60S",
                        "meterflow.livespend.max-stale-age=PT60S",
                        "meterflow.livespend.refresh-scheduler-enabled=false",
                        "meterflow.livespend.refresh-fixed-delay-ms=5000",
                        "meterflow.livespend.refresh-batch-size=50",
                        "meterflow.livespend.inline-event-refresh-enabled=true",
                        "meterflow.livespend.manual-refresh-rate-limit-enabled=true",
                        "meterflow.livespend.manual-refresh-max-requests=12",
                        "meterflow.livespend.manual-refresh-window=PT1M",
                        "meterflow.livespend.idempotency-ttl=P30D"
                )
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context.getBean(MeterFlowLiveSpendProperties.class).cacheTtl())
                            .isEqualTo(java.time.Duration.ofSeconds(60));
                });

        new ApplicationContextRunner()
                .withUserConfiguration(LiveSpendPropertiesTestConfig.class)
                .withPropertyValues(
                        "meterflow.livespend.cache-enabled=true",
                        "meterflow.livespend.cache-ttl=PT60S",
                        "meterflow.livespend.max-stale-age=PT60S",
                        "meterflow.livespend.refresh-scheduler-enabled=false",
                        "meterflow.livespend.refresh-fixed-delay-ms=100",
                        "meterflow.livespend.refresh-batch-size=0",
                        "meterflow.livespend.inline-event-refresh-enabled=true",
                        "meterflow.livespend.manual-refresh-rate-limit-enabled=true",
                        "meterflow.livespend.manual-refresh-max-requests=12",
                        "meterflow.livespend.manual-refresh-window=PT1M",
                        "meterflow.livespend.idempotency-ttl=P30D"
                )
                .run(context -> assertThat(context).hasFailed());
    }

    @Test
    void paymentPropertiesBindCleanlyAcrossProfiles() {
        new ApplicationContextRunner()
                .withUserConfiguration(PaymentPropertiesTestConfig.class)
                .withPropertyValues(
                        "meterflow.payments.auto-collect-on-finalization=true",
                        "meterflow.payments.allow-partial-payments=true",
                        "meterflow.payments.default-provider=MOCK_PROVIDER",
                        "meterflow.payments.idempotency-ttl=P30D",
                        "meterflow.payments.dunning.retry-offset-days[0]=1",
                        "meterflow.payments.dunning.retry-offset-days[1]=3",
                        "meterflow.payments.dunning.retry-offset-days[2]=7",
                        "meterflow.payments.dunning.scheduler-enabled=false",
                        "meterflow.payments.dunning.scheduler-fixed-delay-ms=5000",
                        "meterflow.payments.dunning.scheduler-batch-size=50",
                        "meterflow.payments.mock.default-outcome=SUCCEEDED",
                        "meterflow.payments.mock.simulation-endpoint-enabled=false"
                )
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    MeterFlowPaymentProperties props = context.getBean(MeterFlowPaymentProperties.class);
                    assertThat(props.dunning().retryOffsetDays()).containsExactly(1, 3, 7);
                    assertThat(props.mock().simulationEndpointEnabled()).isFalse();
                });
    }

    @Test
    void webhookAndSimulationPropertiesValidateKeysAndBounds() {
        new ApplicationContextRunner()
                .withUserConfiguration(WebhookPropertiesTestConfig.class)
                .withPropertyValues(
                        "meterflow.webhook.secret-encryption-key=valid-webhook-encryption-key-with-more-than-32-chars",
                        "meterflow.webhook.api-version=2026-01",
                        "meterflow.webhook.secret-grace-period=P1D",
                        "meterflow.webhook.security.require-https=true",
                        "meterflow.webhook.security.allow-private-targets=false",
                        "meterflow.webhook.security.allow-redirects=false",
                        "meterflow.webhook.security.connect-timeout=PT3S",
                        "meterflow.webhook.security.read-timeout=PT5S",
                        "meterflow.webhook.security.max-response-bytes=4096",
                        "meterflow.webhook.security.signature-tolerance=PT5M",
                        "meterflow.webhook.delivery.scheduler-enabled=false",
                        "meterflow.webhook.delivery.scheduler-fixed-delay-ms=2000",
                        "meterflow.webhook.delivery.scheduler-batch-size=50",
                        "meterflow.webhook.delivery.processing-lease=PT2M",
                        "meterflow.webhook.delivery.max-attempts=7",
                        "meterflow.webhook.delivery.retry-backoff-seconds[0]=60",
                        "meterflow.webhook.delivery.min-retry-after-seconds=1",
                        "meterflow.webhook.delivery.max-retry-after-seconds=86400"
                )
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    MeterFlowWebhookProperties props = context.getBean(MeterFlowWebhookProperties.class);
                    assertThat(props.security().requireHttps()).isTrue();
                    assertThat(props.security().allowPrivateTargets()).isFalse();
                    assertThat(props.delivery().maxAttempts()).isEqualTo(7);
                });

        // Fail fast if webhook secret encryption key is shorter than 32 chars
        new ApplicationContextRunner()
                .withUserConfiguration(WebhookPropertiesTestConfig.class)
                .withPropertyValues(
                        "meterflow.webhook.secret-encryption-key=short-key"
                )
                .run(context -> assertThat(context).hasFailed());

        // Simulation properties valid & bounded
        new ApplicationContextRunner()
                .withUserConfiguration(SimulationPropertiesTestConfig.class)
                .withPropertyValues(
                        "meterflow.simulation.engine-version=v1",
                        "meterflow.simulation.allow-draft-alternative-versions=false",
                        "meterflow.simulation.max-history-page-size=100"
                )
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context.getBean(MeterFlowSimulationProperties.class).allowDraftAlternativeVersions())
                            .isFalse();
                });

        new ApplicationContextRunner()
                .withUserConfiguration(SimulationPropertiesTestConfig.class)
                .withPropertyValues(
                        "meterflow.simulation.engine-version=v1",
                        "meterflow.simulation.max-history-page-size=500"
                )
                .run(context -> assertThat(context).hasFailed());
    }

    @EnableConfigurationProperties({
            MeterFlowDatabaseProperties.class,
            MeterFlowRedisProperties.class,
            MeterFlowObservabilityProperties.class,
            MeterFlowSecurityProperties.class
    })
    static class PropertiesTestConfig {
    }

    @EnableConfigurationProperties({
            MeterFlowJwtProperties.class,
            MeterFlowAuthProperties.class
    })
    static class JwtPropertiesTestConfig {
    }

    @EnableConfigurationProperties(MeterFlowLiveSpendProperties.class)
    static class LiveSpendPropertiesTestConfig {
    }

    @EnableConfigurationProperties(MeterFlowPaymentProperties.class)
    static class PaymentPropertiesTestConfig {
    }

    @EnableConfigurationProperties(MeterFlowWebhookProperties.class)
    static class WebhookPropertiesTestConfig {
    }

    @EnableConfigurationProperties(MeterFlowSimulationProperties.class)
    static class SimulationPropertiesTestConfig {
    }
}
