package com.meterflow.webhook;

import com.meterflow.invoicing.api.InvoiceFinalizedEvent;
import com.meterflow.livespend.api.BudgetScope;
import com.meterflow.livespend.api.BudgetThresholdReachedEvent;
import com.meterflow.payments.api.PaymentFailedEvent;
import com.meterflow.shared.api.AuditEventCommand;
import com.meterflow.shared.api.AuditRecorder;
import com.meterflow.shared.api.ClockProvider;
import com.meterflow.shared.domain.CurrencyCode;
import com.meterflow.webhook.api.ReplayWebhookDeliveryRequest;
import com.meterflow.webhook.api.WebhookAttemptTriggerType;
import com.meterflow.webhook.api.WebhookDeliveryStatus;
import com.meterflow.webhook.api.WebhookEventType;
import com.meterflow.webhook.api.WebhookFailureCategory;
import com.meterflow.webhook.api.WebhookRetryDecision;
import com.meterflow.webhook.application.MeterFlowWebhookProperties;
import com.meterflow.webhook.application.SingleWebhookDeliveryExecutor;
import com.meterflow.webhook.application.WebhookDeliveryService;
import com.meterflow.webhook.application.WebhookDeliveryTransactionHelper;
import com.meterflow.webhook.application.WebhookEndpointService;
import com.meterflow.webhook.application.WebhookEventIngestionService;
import com.meterflow.webhook.application.WebhookMetrics;
import com.meterflow.webhook.application.WebhookOrganizationContextResolver;
import com.meterflow.webhook.domain.WebhookDeliveryStateMachine;
import com.meterflow.webhook.domain.WebhookDnsResolver;
import com.meterflow.webhook.domain.WebhookErrorCode;
import com.meterflow.webhook.domain.WebhookException;
import com.meterflow.webhook.domain.WebhookHmacSigner;
import com.meterflow.webhook.domain.WebhookRetryPolicy;
import com.meterflow.webhook.domain.WebhookUrlValidator;
import com.meterflow.webhook.infrastructure.AesGcmSecretEncryptor;
import com.meterflow.webhook.infrastructure.WebhookHttpDispatcher;
import com.meterflow.webhook.infrastructure.persistence.JdbcWebhookInsertHelper;
import com.meterflow.webhook.infrastructure.persistence.WebhookDeliveryAttemptEntity;
import com.meterflow.webhook.infrastructure.persistence.WebhookDeliveryAttemptJpaRepository;
import com.meterflow.webhook.infrastructure.persistence.WebhookDeliveryEntity;
import com.meterflow.webhook.infrastructure.persistence.WebhookDeliveryJpaRepository;
import com.meterflow.webhook.infrastructure.persistence.WebhookEndpointEntity;
import com.meterflow.webhook.infrastructure.persistence.WebhookEndpointJpaRepository;
import com.meterflow.webhook.infrastructure.persistence.WebhookEndpointSecretEntity;
import com.meterflow.webhook.infrastructure.persistence.WebhookEndpointSecretJpaRepository;
import com.meterflow.webhook.infrastructure.persistence.WebhookEventEntity;
import com.meterflow.webhook.infrastructure.persistence.WebhookEventJpaRepository;
import com.meterflow.webhook.infrastructure.persistence.WebhookReplayRecordEntity;
import com.meterflow.webhook.infrastructure.persistence.WebhookReplayRecordJpaRepository;
import com.sun.net.httpserver.HttpServer;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.math.BigDecimal;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class WebhookDeliveryAndReplayWorkflowTest {

    private static final String TEST_MASTER_KEY = "unit-test-webhook-aes-256-gcm-master-key-32-chars!";

    @Mock private JdbcTemplate jdbcTemplate;
    @Mock private JdbcWebhookInsertHelper insertHelper;
    @Mock private WebhookDeliveryJpaRepository deliveryRepository;
    @Mock private WebhookDeliveryAttemptJpaRepository attemptRepository;
    @Mock private WebhookReplayRecordJpaRepository replayRepository;
    @Mock private WebhookEndpointJpaRepository endpointRepository;
    @Mock private WebhookEndpointSecretJpaRepository secretRepository;
    @Mock private WebhookEventJpaRepository eventRepository;
    @Mock private WebhookEndpointService endpointService;
    @Mock private WebhookOrganizationContextResolver contextResolver;
    @Mock private AuditRecorder auditRecorder;

    private final AtomicReference<Instant> clock = new AtomicReference<>(Instant.parse("2026-10-05T10:00:00Z"));
    private final ClockProvider clockProvider = clock::get;
    private final WebhookHmacSigner hmacSigner = new WebhookHmacSigner();
    private final WebhookUrlValidator urlValidator = new WebhookUrlValidator();
    private final WebhookRetryPolicy retryPolicy = new WebhookRetryPolicy();
    private final WebhookDeliveryStateMachine stateMachine = new WebhookDeliveryStateMachine();
    private final AesGcmSecretEncryptor encryptor = new AesGcmSecretEncryptor(TEST_MASTER_KEY);
    private final SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();
    private final ObjectMapper objectMapper = new ObjectMapper();

    private HttpServer httpServer;
    private WebhookMetrics webhookMetrics;

    @BeforeEach
    void setUp() {
        webhookMetrics = new WebhookMetrics(meterRegistry, deliveryRepository);
    }

    @AfterEach
    void tearDown() {
        if (httpServer != null) {
            httpServer.stop(0);
        }
    }

    private MeterFlowWebhookProperties localTestProperties(Duration readTimeout, boolean allowPrivate) {
        return new MeterFlowWebhookProperties(
                TEST_MASTER_KEY,
                "2026-01",
                Duration.ofDays(1),
                new MeterFlowWebhookProperties.SecurityConfig(
                        false,
                        allowPrivate,
                        false,
                        Duration.ofSeconds(2),
                        readTimeout,
                        4096,
                        Duration.ofMinutes(5)
                ),
                new MeterFlowWebhookProperties.DeliveryConfig(
                        false,
                        2000,
                        50,
                        Duration.ofMinutes(2),
                        7,
                        List.of(60L, 300L, 900L, 3600L, 21600L, 86400L),
                        1L,
                        86400L
                )
        );
    }

    @Test
    void signedHttpDeliverySucceedsAgainstEmbeddedServerAndVerifiesCanonicalRawBodyHmac() throws IOException {
        List<CapturedRequest> captured = new CopyOnWriteArrayList<>();
        httpServer = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        httpServer.createContext("/webhooks/meterflow", exchange -> {
            byte[] body = exchange.getRequestBody().readAllBytes();
            captured.add(new CapturedRequest(
                    new String(body, StandardCharsets.UTF_8),
                    exchange.getRequestHeaders().getFirst("X-MeterFlow-Event-Id"),
                    exchange.getRequestHeaders().getFirst("X-MeterFlow-Event-Type"),
                    exchange.getRequestHeaders().getFirst("X-MeterFlow-Timestamp"),
                    exchange.getRequestHeaders().getFirst("X-MeterFlow-Signature"),
                    exchange.getRequestHeaders().getFirst("X-MeterFlow-Delivery-Id")
            ));
            byte[] resp = "{\"received\":true}".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, resp.length);
            exchange.getResponseBody().write(resp);
            exchange.close();
        });
        httpServer.start();
        String url = "http://127.0.0.1:" + httpServer.getAddress().getPort() + "/webhooks/meterflow";

        UUID orgId = UUID.randomUUID();
        UUID endpointId = UUID.randomUUID();
        UUID secretId = UUID.randomUUID();
        UUID eventId = UUID.randomUUID();
        UUID deliveryId = UUID.randomUUID();
        String plainSecret = "whsec_testsigningsecret00112233445566778899aabb";
        String rawPayload = "{\"eventId\":\"" + eventId + "\",\"eventType\":\"invoice.finalised\",\"data\":{\"invoiceId\":\"inv-1\"}}";

        WebhookEndpointEntity endpoint = new WebhookEndpointEntity(endpointId, orgId, null, url, "Primary", true, clock.get());
        WebhookEndpointSecretEntity secret = new WebhookEndpointSecretEntity(
                secretId, endpointId, orgId, 1, "whsec_testsi", encryptor.encrypt(plainSecret), clock.get());
        WebhookEventEntity event = new WebhookEventEntity(
                eventId, orgId, UUID.randomUUID(), UUID.randomUUID(), WebhookEventType.INVOICE_FINALISED,
                "2026-01", UUID.randomUUID(), rawPayload, Map.of("eventType", "invoice.finalised"), clock.get(), clock.get());
        WebhookDeliveryEntity delivery = new WebhookDeliveryEntity(
                deliveryId, orgId, eventId, endpointId, secretId, WebhookEventType.INVOICE_FINALISED,
                WebhookDeliveryStatus.PENDING, 0, clock.get(), clock.get(), clock.get());

        when(deliveryRepository.claimDueById(deliveryId, clock.get())).thenReturn(Optional.of(delivery));
        when(deliveryRepository.findForUpdateByIdAndOrganizationId(deliveryId, orgId)).thenReturn(Optional.of(delivery));
        when(endpointRepository.findById(endpointId)).thenReturn(Optional.of(endpoint));
        when(endpointRepository.findForUpdateByIdAndOrganizationId(endpointId, orgId)).thenReturn(Optional.of(endpoint));
        when(secretRepository.findById(secretId)).thenReturn(Optional.of(secret));
        when(eventRepository.findById(eventId)).thenReturn(Optional.of(event));

        var props = localTestProperties(Duration.ofSeconds(3), true);
        var txHelper = new WebhookDeliveryTransactionHelper(
                jdbcTemplate, deliveryRepository, attemptRepository, replayRepository,
                endpointRepository, secretRepository, eventRepository, stateMachine,
                retryPolicy, hmacSigner, encryptor, auditRecorder, clockProvider, props, webhookMetrics);
        WebhookDnsResolver loopbackDns = h -> List.of(InetAddress.getByAddress(new byte[]{127, 0, 0, 1}));
        var dispatcher = new WebhookHttpDispatcher(urlValidator, loopbackDns);
        var executor = new SingleWebhookDeliveryExecutor(txHelper, dispatcher, props, webhookMetrics);

        var outcome = executor.processDueDelivery(deliveryId);

        assertThat(outcome).isEqualTo(SingleWebhookDeliveryExecutor.DispatchOutcome.SUCCEEDED);
        assertThat(delivery.getStatus()).isEqualTo(WebhookDeliveryStatus.SUCCEEDED);
        assertThat(delivery.getAttemptCount()).isEqualTo(1);
        assertThat(delivery.getLastHttpStatus()).isEqualTo(200);
        assertThat(endpoint.getLastSucceededAt()).isEqualTo(clock.get());

        assertThat(captured).hasSize(1);
        CapturedRequest req = captured.get(0);
        assertThat(req.body()).isEqualTo(rawPayload);
        assertThat(req.eventId()).isEqualTo(eventId.toString());
        assertThat(req.eventType()).isEqualTo("invoice.finalised");
        assertThat(req.deliveryId()).isEqualTo(deliveryId.toString());
        assertThat(hmacSigner.verifySignature(
                plainSecret, req.signature(), req.body(), clock.get().getEpochSecond(), 300).valid()).isTrue();

        // Confirm claim transaction flushed PROCESSING before attempt was persisted after HTTP call
        InOrder order = inOrder(deliveryRepository, attemptRepository);
        order.verify(deliveryRepository).claimDueById(deliveryId, clock.get());
        order.verify(deliveryRepository).saveAndFlush(delivery);
        order.verify(attemptRepository).saveAndFlush(any(WebhookDeliveryAttemptEntity.class));
    }

    @Test
    void handlesRetryAfter429RedirectRejectionReadTimeoutAndDnsRebindingProtection() throws IOException {
        AtomicInteger mode = new AtomicInteger(0);
        httpServer = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        httpServer.createContext("/target", exchange -> {
            int m = mode.get();
            if (m == 0) {
                exchange.getResponseHeaders().add("Retry-After", "120");
                exchange.sendResponseHeaders(429, -1);
            } else if (m == 1) {
                exchange.getResponseHeaders().add("Location", "http://169.254.169.254/latest/meta-data");
                exchange.sendResponseHeaders(302, -1);
            } else if (m == 2) {
                exchange.sendResponseHeaders(400, -1);
            } else {
                try {
                    Thread.sleep(600);
                } catch (InterruptedException ignored) {
                }
                exchange.sendResponseHeaders(200, -1);
            }
            exchange.close();
        });
        httpServer.start();
        String url = "http://127.0.0.1:" + httpServer.getAddress().getPort() + "/target";

        UUID orgId = UUID.randomUUID();
        UUID endpointId = UUID.randomUUID();
        UUID secretId = UUID.randomUUID();
        UUID eventId = UUID.randomUUID();
        String secretPlain = "whsec_retrytest00112233445566778899aabbccdd";

        WebhookEndpointEntity endpoint = new WebhookEndpointEntity(endpointId, orgId, null, url, "Retry", true, clock.get());
        WebhookEndpointSecretEntity secret = new WebhookEndpointSecretEntity(
                secretId, endpointId, orgId, 1, "whsec_retryt", encryptor.encrypt(secretPlain), clock.get());
        WebhookEventEntity event = new WebhookEventEntity(
                eventId, orgId, UUID.randomUUID(), UUID.randomUUID(), WebhookEventType.PAYMENT_FAILED,
                "2026-01", UUID.randomUUID(), "{\"ok\":false}", Map.of(), clock.get(), clock.get());

        // Strict DNS resolver initially returns loopback ONLY if allowPrivate=true; test DNS rebinding separately below
        var props = localTestProperties(Duration.ofSeconds(2), true);
        var txHelper = new WebhookDeliveryTransactionHelper(
                jdbcTemplate, deliveryRepository, attemptRepository, replayRepository,
                endpointRepository, secretRepository, eventRepository, stateMachine,
                retryPolicy, hmacSigner, encryptor, auditRecorder, clockProvider, props, webhookMetrics);
        WebhookDnsResolver loopbackDns = h -> List.of(InetAddress.getByAddress(new byte[]{127, 0, 0, 1}));
        var dispatcher = new WebhookHttpDispatcher(urlValidator, loopbackDns);
        var executor = new SingleWebhookDeliveryExecutor(txHelper, dispatcher, props, webhookMetrics);

        when(endpointRepository.findById(endpointId)).thenReturn(Optional.of(endpoint));
        when(endpointRepository.findForUpdateByIdAndOrganizationId(endpointId, orgId)).thenReturn(Optional.of(endpoint));
        when(secretRepository.findById(secretId)).thenReturn(Optional.of(secret));
        when(eventRepository.findById(eventId)).thenReturn(Optional.of(event));

        // 1. 429 Retry-After: 120
        mode.set(0);
        UUID deliv429Id = UUID.randomUUID();
        WebhookDeliveryEntity deliv429 = new WebhookDeliveryEntity(
                deliv429Id, orgId, eventId, endpointId, secretId, WebhookEventType.PAYMENT_FAILED,
                WebhookDeliveryStatus.PENDING, 0, clock.get(), clock.get(), clock.get());
        when(deliveryRepository.claimDueById(deliv429Id, clock.get())).thenReturn(Optional.of(deliv429));
        when(deliveryRepository.findForUpdateByIdAndOrganizationId(deliv429Id, orgId)).thenReturn(Optional.of(deliv429));
        assertThat(executor.processDueDelivery(deliv429Id))
                .isEqualTo(SingleWebhookDeliveryExecutor.DispatchOutcome.RETRY_SCHEDULED);
        assertThat(deliv429.getLastFailureCategory()).isEqualTo(WebhookFailureCategory.HTTP_429);
        assertThat(deliv429.getNextRetryAt()).isEqualTo(clock.get().plusSeconds(120));

        // 2. 302 redirect rejected permanently without following redirect
        mode.set(1);
        UUID deliv302Id = UUID.randomUUID();
        WebhookDeliveryEntity deliv302 = new WebhookDeliveryEntity(
                deliv302Id, orgId, eventId, endpointId, secretId, WebhookEventType.PAYMENT_FAILED,
                WebhookDeliveryStatus.PENDING, 0, clock.get(), clock.get(), clock.get());
        when(deliveryRepository.claimDueById(deliv302Id, clock.get())).thenReturn(Optional.of(deliv302));
        when(deliveryRepository.findForUpdateByIdAndOrganizationId(deliv302Id, orgId)).thenReturn(Optional.of(deliv302));
        assertThat(executor.processDueDelivery(deliv302Id))
                .isEqualTo(SingleWebhookDeliveryExecutor.DispatchOutcome.FAILED_PERMANENTLY);
        assertThat(deliv302.getLastFailureCategory()).isEqualTo(WebhookFailureCategory.REDIRECT_BLOCKED);

        // 3. 400 Bad Request fails permanently
        mode.set(2);
        UUID deliv400Id = UUID.randomUUID();
        WebhookDeliveryEntity deliv400 = new WebhookDeliveryEntity(
                deliv400Id, orgId, eventId, endpointId, secretId, WebhookEventType.PAYMENT_FAILED,
                WebhookDeliveryStatus.PENDING, 0, clock.get(), clock.get(), clock.get());
        when(deliveryRepository.claimDueById(deliv400Id, clock.get())).thenReturn(Optional.of(deliv400));
        when(deliveryRepository.findForUpdateByIdAndOrganizationId(deliv400Id, orgId)).thenReturn(Optional.of(deliv400));
        assertThat(executor.processDueDelivery(deliv400Id))
                .isEqualTo(SingleWebhookDeliveryExecutor.DispatchOutcome.FAILED_PERMANENTLY);
        assertThat(deliv400.getLastFailureCategory()).isEqualTo(WebhookFailureCategory.HTTP_4XX);

        // 4. Slow endpoint exceeds 120ms timeout -> TIMEOUT retry scheduled (+60s attempt 1 backoff)
        mode.set(3);
        var timeoutProps = localTestProperties(Duration.ofMillis(120), true);
        var timeoutExecutor = new SingleWebhookDeliveryExecutor(txHelper, dispatcher, timeoutProps, webhookMetrics);
        UUID delivTimeoutId = UUID.randomUUID();
        WebhookDeliveryEntity delivTimeout = new WebhookDeliveryEntity(
                delivTimeoutId, orgId, eventId, endpointId, secretId, WebhookEventType.PAYMENT_FAILED,
                WebhookDeliveryStatus.PENDING, 0, clock.get(), clock.get(), clock.get());
        when(deliveryRepository.claimDueById(delivTimeoutId, clock.get())).thenReturn(Optional.of(delivTimeout));
        when(deliveryRepository.findForUpdateByIdAndOrganizationId(delivTimeoutId, orgId)).thenReturn(Optional.of(delivTimeout));
        assertThat(timeoutExecutor.processDueDelivery(delivTimeoutId))
                .isEqualTo(SingleWebhookDeliveryExecutor.DispatchOutcome.RETRY_SCHEDULED);
        assertThat(delivTimeout.getLastFailureCategory()).isEqualTo(WebhookFailureCategory.TIMEOUT);
        assertThat(delivTimeout.getNextRetryAt()).isEqualTo(clock.get().plusSeconds(60));

        // 5. Simulated DNS rebinding at delivery dispatch time (strict SSRF config)
        AtomicBoolean rebindNow = new AtomicBoolean(false);
        WebhookDnsResolver rebindingDns = host -> rebindNow.get()
                ? List.of(InetAddress.getByAddress(new byte[]{10, 0, 0, 8}))
                : List.of(InetAddress.getByAddress(new byte[]{93, (byte) 184, (byte) 216, 34}));
        WebhookEndpointEntity extEndpoint = new WebhookEndpointEntity(
                endpointId, orgId, null, "https://customer-hook.example/events", "Ext", true, clock.get());
        rebindNow.set(true); // DNS switches to 10.0.0.8 before HTTP dispatch
        var strictProps = new MeterFlowWebhookProperties(
                TEST_MASTER_KEY, "2026-01", Duration.ofDays(1),
                new MeterFlowWebhookProperties.SecurityConfig(true, false, false, Duration.ofSeconds(1), Duration.ofSeconds(1), 4096, Duration.ofMinutes(5)),
                props.delivery());
        var strictExecutor = new SingleWebhookDeliveryExecutor(
                txHelper, new WebhookHttpDispatcher(urlValidator, rebindingDns), strictProps, webhookMetrics);
        UUID rebindDeliveryId = UUID.randomUUID();
        WebhookDeliveryEntity rebindDelivery = new WebhookDeliveryEntity(
                rebindDeliveryId, orgId, eventId, endpointId, secretId, WebhookEventType.PAYMENT_FAILED,
                WebhookDeliveryStatus.PENDING, 0, clock.get(), clock.get(), clock.get());
        when(endpointRepository.findById(endpointId)).thenReturn(Optional.of(extEndpoint));
        when(deliveryRepository.claimDueById(rebindDeliveryId, clock.get())).thenReturn(Optional.of(rebindDelivery));
        when(deliveryRepository.findForUpdateByIdAndOrganizationId(rebindDeliveryId, orgId)).thenReturn(Optional.of(rebindDelivery));

        assertThat(strictExecutor.processDueDelivery(rebindDeliveryId))
                .isEqualTo(SingleWebhookDeliveryExecutor.DispatchOutcome.FAILED_PERMANENTLY);
        assertThat(rebindDelivery.getLastFailureCategory()).isEqualTo(WebhookFailureCategory.SSRF_BLOCKED);
    }

    @Test
    void manualReplayPreservesOriginalEventAndRawPayloadUsesActiveRotatedSecretAndEnforcesIdempotency() throws IOException {
        List<CapturedRequest> captured = new CopyOnWriteArrayList<>();
        httpServer = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        httpServer.createContext("/replay-hook", exchange -> {
            byte[] body = exchange.getRequestBody().readAllBytes();
            captured.add(new CapturedRequest(
                    new String(body, StandardCharsets.UTF_8),
                    exchange.getRequestHeaders().getFirst("X-MeterFlow-Event-Id"),
                    exchange.getRequestHeaders().getFirst("X-MeterFlow-Event-Type"),
                    exchange.getRequestHeaders().getFirst("X-MeterFlow-Timestamp"),
                    exchange.getRequestHeaders().getFirst("X-MeterFlow-Signature"),
                    exchange.getRequestHeaders().getFirst("X-MeterFlow-Delivery-Id")
            ));
            exchange.sendResponseHeaders(200, -1);
            exchange.close();
        });
        httpServer.start();
        String url = "http://127.0.0.1:" + httpServer.getAddress().getPort() + "/replay-hook";

        UUID orgId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        UUID endpointId = UUID.randomUUID();
        UUID v1SecretId = UUID.randomUUID();
        UUID v2SecretId = UUID.randomUUID();
        UUID eventId = UUID.randomUUID();
        UUID deliveryId = UUID.randomUUID();
        String v2SecretPlain = "whsec_rotatedv2active00112233445566778899";
        String originalRawPayload = "{\"eventId\":\"" + eventId + "\",\"eventType\":\"usage.threshold_reached\",\"data\":{\"thresholdPercent\":80}}";

        WebhookEndpointEntity endpoint = new WebhookEndpointEntity(endpointId, orgId, null, url, "Replay", true, clock.get());
        WebhookEndpointSecretEntity v2Secret = new WebhookEndpointSecretEntity(
                v2SecretId, endpointId, orgId, 2, "whsec_rotate", encryptor.encrypt(v2SecretPlain), clock.get());
        WebhookEventEntity event = new WebhookEventEntity(
                eventId, orgId, UUID.randomUUID(), UUID.randomUUID(), WebhookEventType.USAGE_THRESHOLD_REACHED,
                "2026-01", UUID.randomUUID(), originalRawPayload, Map.of(), clock.get(), clock.get());
        WebhookDeliveryEntity delivery = new WebhookDeliveryEntity(
                deliveryId, orgId, eventId, endpointId, v1SecretId, WebhookEventType.USAGE_THRESHOLD_REACHED,
                WebhookDeliveryStatus.FAILED_PERMANENTLY, 7, null, clock.get().minusSeconds(600), clock.get());

        var props = localTestProperties(Duration.ofSeconds(3), true);
        var txHelper = new WebhookDeliveryTransactionHelper(
                jdbcTemplate, deliveryRepository, attemptRepository, replayRepository,
                endpointRepository, secretRepository, eventRepository, stateMachine,
                retryPolicy, hmacSigner, encryptor, auditRecorder, clockProvider, props, webhookMetrics);
        WebhookDnsResolver loopbackDns = h -> List.of(InetAddress.getByAddress(new byte[]{127, 0, 0, 1}));
        var executor = new SingleWebhookDeliveryExecutor(txHelper, new WebhookHttpDispatcher(urlValidator, loopbackDns), props, webhookMetrics);
        var deliveryService = new WebhookDeliveryService(
                contextResolver, endpointService, endpointRepository, eventRepository,
                deliveryRepository, attemptRepository, replayRepository, txHelper, executor, clockProvider, props);

        var tenant = new WebhookOrganizationContextResolver.AuthorizedTenant(orgId, userId, "DEVELOPER", "dev@acme.io");
        when(contextResolver.resolveAndAuthorize(orgId.toString(), com.meterflow.customer.api.OrganizationPermission.API_INTEGRATION_MANAGE))
                .thenReturn(tenant);
        when(contextResolver.resolveAndAuthorize(orgId.toString(), com.meterflow.customer.api.OrganizationPermission.ORG_READ))
                .thenReturn(tenant);
        when(replayRepository.findByOrganizationIdAndIdempotencyKey(orgId, "replay-key-1"))
                .thenReturn(Optional.empty());
        when(deliveryRepository.findForUpdateByIdAndOrganizationId(deliveryId, orgId)).thenReturn(Optional.of(delivery));
        when(deliveryRepository.findByIdAndOrganizationId(deliveryId, orgId)).thenReturn(Optional.of(delivery));
        when(endpointRepository.findByIdAndOrganizationId(endpointId, orgId)).thenReturn(Optional.of(endpoint));
        when(endpointRepository.findForUpdateByIdAndOrganizationId(endpointId, orgId)).thenReturn(Optional.of(endpoint));
        when(endpointRepository.findById(endpointId)).thenReturn(Optional.of(endpoint));
        when(secretRepository.findByWebhookEndpointIdAndStatus(endpointId, com.meterflow.webhook.api.WebhookSecretStatus.ACTIVE))
                .thenReturn(Optional.of(v2Secret));
        when(eventRepository.findById(eventId)).thenReturn(Optional.of(event));
        when(attemptRepository.findByWebhookDeliveryIdOrderByAttemptNumberAsc(deliveryId)).thenReturn(List.of());
        when(replayRepository.findByWebhookDeliveryIdOrderByRequestedAtDesc(deliveryId)).thenReturn(List.of());

        var outcome = deliveryService.replayDelivery(
                orgId.toString(), deliveryId, "replay-key-1",
                new ReplayWebhookDeliveryRequest("Customer recovered receiver endpoint"), "127.0.0.1");

        assertThat(outcome.idempotentReplay()).isFalse();
        assertThat(delivery.getStatus()).isEqualTo(WebhookDeliveryStatus.SUCCEEDED);
        assertThat(delivery.getAttemptCount()).isEqualTo(8);
        assertThat(captured).hasSize(1);
        assertThat(captured.get(0).eventId()).isEqualTo(eventId.toString());
        assertThat(captured.get(0).body()).isEqualTo(originalRawPayload);
        assertThat(hmacSigner.verifySignature(
                v2SecretPlain, captured.get(0).signature(), originalRawPayload, clock.get().getEpochSecond(), 300).valid())
                .isTrue();

        ArgumentCaptor<WebhookReplayRecordEntity> replayCaptor = ArgumentCaptor.forClass(WebhookReplayRecordEntity.class);
        verify(replayRepository).saveAndFlush(replayCaptor.capture());
        assertThat(replayCaptor.getValue().getReason()).isEqualTo("Customer recovered receiver endpoint");

        ArgumentCaptor<WebhookDeliveryAttemptEntity> attCaptor = ArgumentCaptor.forClass(WebhookDeliveryAttemptEntity.class);
        verify(attemptRepository).saveAndFlush(attCaptor.capture());
        assertThat(attCaptor.getValue().getTriggerType()).isEqualTo(WebhookAttemptTriggerType.MANUAL_REPLAY);
        assertThat(attCaptor.getValue().getSecretVersionUsed()).isEqualTo(2);

        // Idempotent retry returns without re-sending HTTP request; different reason conflicts
        WebhookReplayRecordEntity existing = replayCaptor.getValue();
        when(replayRepository.findByOrganizationIdAndIdempotencyKey(orgId, "replay-key-1"))
                .thenReturn(Optional.of(existing));
        var dupOutcome = deliveryService.replayDelivery(
                orgId.toString(), deliveryId, "replay-key-1",
                new ReplayWebhookDeliveryRequest("Customer recovered receiver endpoint"), "127.0.0.1");
        assertThat(dupOutcome.idempotentReplay()).isTrue();
        assertThat(captured).hasSize(1);

        assertThatThrownBy(() -> deliveryService.replayDelivery(
                orgId.toString(), deliveryId, "replay-key-1",
                new ReplayWebhookDeliveryRequest("Different audit reason"), "127.0.0.1"))
                .isInstanceOf(WebhookException.class)
                .extracting(e -> ((WebhookException) e).getErrorCode())
                .isEqualTo(WebhookErrorCode.IDEMPOTENCY_CONFLICT);
    }

    @Test
    void ingestsThreeCanonicalEventsAndReclaimsStaleProcessingLeases() {
        var props = localTestProperties(Duration.ofSeconds(3), false);
        WebhookEventIngestionService ingestionService = new WebhookEventIngestionService(
                endpointRepository, secretRepository, eventRepository, insertHelper,
                objectMapper, clockProvider, props, webhookMetrics);

        UUID orgId = UUID.randomUUID();
        UUID custId = UUID.randomUUID();
        UUID endpointId = UUID.randomUUID();
        UUID secretId = UUID.randomUUID();
        WebhookEndpointEntity endpoint = new WebhookEndpointEntity(
                endpointId, orgId, null, "https://customer.example/wh", "All", true, clock.get());
        WebhookEndpointSecretEntity secret = new WebhookEndpointSecretEntity(
                secretId, endpointId, orgId, 1, "whsec_abc123", "v1:cipher", clock.get());

        when(endpointRepository.findMatchingActiveEndpoints(eq(orgId), eq(custId), anyString()))
                .thenReturn(List.of(endpoint));
        when(secretRepository.findByWebhookEndpointIdAndStatus(endpointId, com.meterflow.webhook.api.WebhookSecretStatus.ACTIVE))
                .thenReturn(Optional.of(secret));
        when(insertHelper.tryInsertWebhookEvent(any(), eq(orgId), eq(custId), any(), any(), any(), any(), anyString(), any(), any()))
                .thenAnswer(inv -> Optional.of(inv.getArgument(0, UUID.class)));

        ingestionService.ingestInvoiceFinalised(new InvoiceFinalizedEvent(
                UUID.randomUUID(), "INV-2026-0001", orgId, custId, UUID.randomUUID(), UUID.randomUUID(),
                CurrencyCode.USD, new BigDecimal("100.0000"), new BigDecimal("15.0000"), new BigDecimal("115.0000"),
                clock.get(), clock.get().plusSeconds(86400), clock.get()));
        ingestionService.ingestPaymentFailed(new PaymentFailedEvent(
                UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), orgId, custId,
                UUID.randomUUID(), UUID.randomUUID(), new BigDecimal("115.0000"), CurrencyCode.USD,
                1, 1, "INSUFFICIENT_FUNDS", "Card declined", clock.get()));
        ingestionService.ingestUsageThresholdReached(new BudgetThresholdReachedEvent(
                UUID.randomUUID(), orgId, custId, UUID.randomUUID(), "Monthly API Budget", BudgetScope.CUSTOMER,
                UUID.randomUUID(), null, "2026-10",
                clock.get().minusSeconds(86400), clock.get().plusSeconds(86400), 80,
                new BigDecimal("82.0000"), new BigDecimal("100.0000"), new BigDecimal("82.00"),
                CurrencyCode.USD, clock.get(), UUID.randomUUID()));

        verify(insertHelper).tryInsertWebhookEvent(any(), eq(orgId), eq(custId), any(),
                eq(WebhookEventType.INVOICE_FINALISED), eq("2026-01"), any(), anyString(), any(), any());
        verify(insertHelper).tryInsertWebhookEvent(any(), eq(orgId), eq(custId), any(),
                eq(WebhookEventType.PAYMENT_FAILED), eq("2026-01"), any(), anyString(), any(), any());
        verify(insertHelper).tryInsertWebhookEvent(any(), eq(orgId), eq(custId), any(),
                eq(WebhookEventType.USAGE_THRESHOLD_REACHED), eq("2026-01"), any(), anyString(), any(), any());

        // Verify stale processing lease reclamation moves stuck PROCESSING delivery back to RETRY_SCHEDULED
        UUID stuckId = UUID.randomUUID();
        WebhookDeliveryEntity stuck = new WebhookDeliveryEntity(
                stuckId, orgId, UUID.randomUUID(), endpointId, secretId, WebhookEventType.INVOICE_FINALISED,
                WebhookDeliveryStatus.PENDING, 0, clock.get(), clock.get().minusSeconds(300), clock.get());
        stuck.beginAttempt(secretId, clock.get().minusSeconds(180), clock.get().minusSeconds(60));
        when(deliveryRepository.claimStaleProcessingById(stuckId, clock.get())).thenReturn(Optional.of(stuck));

        var txHelper = new WebhookDeliveryTransactionHelper(
                jdbcTemplate, deliveryRepository, attemptRepository, replayRepository,
                endpointRepository, secretRepository, eventRepository, stateMachine,
                retryPolicy, hmacSigner, encryptor, auditRecorder, clockProvider, props, webhookMetrics);
        assertThat(txHelper.reclaimStaleLease(stuckId)).isTrue();
        assertThat(stuck.getStatus()).isEqualTo(WebhookDeliveryStatus.RETRY_SCHEDULED);
        assertThat(stuck.getNextRetryAt()).isEqualTo(clock.get());
        verify(deliveryRepository, atLeastOnce()).saveAndFlush(stuck);
    }

    private record CapturedRequest(
            String body,
            String eventId,
            String eventType,
            String timestamp,
            String signature,
            String deliveryId
    ) {
    }
}
