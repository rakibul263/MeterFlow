package com.meterflow;

import com.meterflow.customer.api.OrganizationAccessApi;
import com.meterflow.customer.api.OrganizationPermission;
import com.meterflow.customer.api.OrganizationRole;
import com.meterflow.metering.api.AggregationType;
import com.meterflow.metering.api.CreateMetricRequest;
import com.meterflow.metering.api.MetricStatus;
import com.meterflow.metering.api.PropertyDataType;
import com.meterflow.metering.api.UpdateMetricRequest;
import com.meterflow.metering.application.MetricCatalogueService;
import com.meterflow.metering.application.OrganizationContextResolver;
import com.meterflow.metering.domain.MetricDefinition;
import com.meterflow.metering.domain.MeteringErrorCode;
import com.meterflow.metering.domain.MeteringException;
import com.meterflow.metering.infrastructure.MetricDefinitionJpaRepository;
import com.meterflow.metering.infrastructure.MetricFilterJpaRepository;
import com.meterflow.metering.infrastructure.UsageEventJpaRepository;
import com.meterflow.shared.api.AuditRecorder;
import com.meterflow.shared.api.AuthenticatedActor;
import com.meterflow.shared.api.ClockProvider;
import com.meterflow.shared.api.CurrentActorAccessor;
import com.meterflow.shared.api.PlatformRole;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Unit tests verifying metric catalogue CRUD guards, archive immutability, in-use structural lock,
 * and multi-organization context resolution rules.
 */
class MetricCatalogueServiceTest {

    private MetricDefinitionJpaRepository metricRepo;
    private MetricFilterJpaRepository filterRepo;
    private UsageEventJpaRepository usageEventRepo;
    private OrganizationAccessApi orgAccessApi;
    private CurrentActorAccessor actorAccessor;
    private MetricCatalogueService service;

    private final UUID userId = UUID.randomUUID();
    private final UUID orgId = UUID.randomUUID();
    private final Instant fixedNow = Instant.parse("2026-12-08T10:00:00Z");

    @BeforeEach
    void setUp() {
        metricRepo = mock(MetricDefinitionJpaRepository.class);
        filterRepo = mock(MetricFilterJpaRepository.class);
        usageEventRepo = mock(UsageEventJpaRepository.class);
        orgAccessApi = mock(OrganizationAccessApi.class);
        actorAccessor = mock(CurrentActorAccessor.class);
        AuditRecorder auditRecorder = mock(AuditRecorder.class);
        ClockProvider clock = () -> fixedNow;

        when(actorAccessor.getRequiredActor()).thenReturn(new AuthenticatedActor(userId, "owner@acme.io", PlatformRole.USER));
        when(orgAccessApi.findActiveOrganizationIds(userId)).thenReturn(List.of(orgId));
        when(orgAccessApi.requirePermission(orgId, OrganizationPermission.BILLING_MANAGE)).thenReturn(OrganizationRole.OWNER);
        when(orgAccessApi.requirePermission(orgId, OrganizationPermission.ORG_READ)).thenReturn(OrganizationRole.OWNER);

        OrganizationContextResolver resolver = new OrganizationContextResolver(actorAccessor, orgAccessApi);
        service = new MetricCatalogueService(metricRepo, filterRepo, usageEventRepo, resolver, auditRecorder, clock);
    }

    @Test
    void rejectsDuplicateMetricCodeWithinOrganization() {
        when(metricRepo.existsByOrganizationIdAndCode(orgId, "AI_TOKENS")).thenReturn(true);

        var req = new CreateMetricRequest(
                "ai_tokens", null, "AI Tokens", null, "tokens",
                AggregationType.SUM, null, null, List.of(), Map.of());

        assertThatThrownBy(() -> service.createMetric(null, req, "127.0.0.1"))
                .isInstanceOf(MeteringException.class)
                .satisfies(e -> assertThat(((MeteringException) e).getErrorCode())
                        .isEqualTo(MeteringErrorCode.METRIC_ALREADY_EXISTS));
    }

    @Test
    void preventsStructuralMutationOnceUsageEventsExistAndPreventsArchivedEdits() {
        UUID metricId = UUID.randomUUID();
        MetricDefinition metric = new MetricDefinition(
                metricId, orgId, "API_REQUESTS", "API_REQUESTS", "API Requests", null,
                "requests", AggregationType.COUNT, null, null, Map.of(), fixedNow);

        when(metricRepo.findByIdAndOrganizationId(metricId, orgId)).thenReturn(Optional.of(metric));
        when(usageEventRepo.existsByMetricId(metricId)).thenReturn(true);
        when(filterRepo.findByMetricDefinitionIdOrderByCreatedAtAsc(metricId)).thenReturn(List.of());

        // Attempting to switch COUNT -> SUM when usage events already exist is blocked
        var structuralEdit = new UpdateMetricRequest(
                null, null, null, AggregationType.SUM, null, PropertyDataType.NUMBER, null, null);
        assertThatThrownBy(() -> service.updateMetric(null, metricId, structuralEdit, "127.0.0.1"))
                .isInstanceOf(MeteringException.class)
                .satisfies(e -> assertThat(((MeteringException) e).getErrorCode())
                        .isEqualTo(MeteringErrorCode.METRIC_IN_USE));

        // Archiving works cleanly and renders subsequent edits rejected
        var archived = service.archiveMetric(null, metricId, "127.0.0.1");
        assertThat(archived.status()).isEqualTo(MetricStatus.ARCHIVED);
        assertThat(archived.active()).isFalse();

        var nameEdit = new UpdateMetricRequest("Renamed", null, null, null, null, null, null, null);
        assertThatThrownBy(() -> service.updateMetric(null, metricId, nameEdit, "127.0.0.1"))
                .isInstanceOf(MeteringException.class)
                .satisfies(e -> assertThat(((MeteringException) e).getErrorCode())
                        .isEqualTo(MeteringErrorCode.METRIC_ARCHIVED));
    }

    @Test
    void multiOrgUserMustSpecifyExplicitOrganizationHeader() {
        when(orgAccessApi.findActiveOrganizationIds(userId)).thenReturn(List.of(UUID.randomUUID(), UUID.randomUUID()));

        var req = new CreateMetricRequest(
                "SMS_SENT", null, "SMS Sent", null, "messages",
                AggregationType.SUM, null, null, List.of(), Map.of());

        assertThatThrownBy(() -> service.createMetric(null, req, "127.0.0.1"))
                .isInstanceOf(MeteringException.class)
                .satisfies(e -> assertThat(((MeteringException) e).getErrorCode())
                        .isEqualTo(MeteringErrorCode.ORGANIZATION_CONTEXT_REQUIRED));
    }
}

