package com.meterflow.invoicing.application;

import com.meterflow.customer.api.OrganizationPermission;
import com.meterflow.invoicing.api.CreateTaxRuleRequest;
import com.meterflow.invoicing.api.TaxRuleChangedEvent;
import com.meterflow.invoicing.api.TaxRuleResponse;
import com.meterflow.invoicing.api.UpdateTaxRuleRequest;
import com.meterflow.invoicing.domain.InvoicingErrorCode;
import com.meterflow.invoicing.domain.InvoicingException;
import com.meterflow.invoicing.infrastructure.persistence.TaxRuleEntity;
import com.meterflow.invoicing.infrastructure.persistence.TaxRuleJpaRepository;
import com.meterflow.shared.api.AuditEventCommand;
import com.meterflow.shared.api.AuditRecorder;
import com.meterflow.shared.api.ClockProvider;
import com.meterflow.shared.api.PagedResponse;
import com.meterflow.shared.api.UuidV7Generator;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Application service managing organization-scoped effective-dated tax/VAT rules.
 * Modifying or creating tax rules never mutates already-finalized invoices.
 */
@Service
public class TaxRuleService {

    private final TaxRuleJpaRepository taxRuleRepository;
    private final InvoicingOrganizationContextResolver organizationContextResolver;
    private final AuditRecorder auditRecorder;
    private final ClockProvider clockProvider;
    private final ApplicationEventPublisher eventPublisher;

    public TaxRuleService(
            TaxRuleJpaRepository taxRuleRepository,
            InvoicingOrganizationContextResolver organizationContextResolver,
            AuditRecorder auditRecorder,
            ClockProvider clockProvider,
            ApplicationEventPublisher eventPublisher
    ) {
        this.taxRuleRepository = taxRuleRepository;
        this.organizationContextResolver = organizationContextResolver;
        this.auditRecorder = auditRecorder;
        this.clockProvider = clockProvider;
        this.eventPublisher = eventPublisher;
    }

    @Transactional
    public TaxRuleResponse createTaxRule(String organizationHeader, CreateTaxRuleRequest request, String clientIp) {
        var tenant = organizationContextResolver.resolveAndAuthorize(
                organizationHeader, OrganizationPermission.BILLING_MANAGE);

        String code = request.code().trim().toUpperCase(Locale.ROOT);
        if (request.effectiveTo() != null && !request.effectiveTo().isAfter(request.effectiveFrom())) {
            throw new InvoicingException(
                    InvoicingErrorCode.INVALID_TAX_CONFIGURATION,
                    "Tax rule effectiveTo must be strictly after effectiveFrom."
            );
        }
        if (taxRuleRepository.existsByOrganizationIdAndCodeAndEffectiveFrom(
                tenant.organizationId(), code, request.effectiveFrom())) {
            throw new InvoicingException(
                    InvoicingErrorCode.TAX_RULE_CONFLICT,
                    "Tax rule with code '" + code + "' already exists for effectiveFrom=" + request.effectiveFrom()
            );
        }

        Instant now = clockProvider.now();
        TaxRuleEntity entity = new TaxRuleEntity(
                UuidV7Generator.next(),
                tenant.organizationId(),
                code,
                request.name().trim(),
                request.description() != null ? request.description().trim() : null,
                request.taxType(),
                request.ratePercent(),
                request.resolvedMode(),
                request.resolvedCategory(),
                request.resolvedPriority(),
                request.effectiveFrom(),
                request.effectiveTo(),
                request.resolvedActive(),
                now,
                now
        );
        taxRuleRepository.save(entity);

        auditRecorder.record(new AuditEventCommand(
                tenant.actorUserId(),
                tenant.actorRole(),
                tenant.organizationId(),
                "TAX_RULE_CREATED",
                "TAX_RULE",
                entity.getId(),
                Map.of("code", code, "ratePercent", entity.getRatePercent().toPlainString()),
                clientIp
        ));
        eventPublisher.publishEvent(new TaxRuleChangedEvent(
                tenant.organizationId(), entity.getId(), code, entity.getEffectiveFrom()));
        return InvoicingMapper.toTaxRuleResponse(entity);
    }

    @Transactional
    public TaxRuleResponse updateTaxRule(
            String organizationHeader,
            UUID taxRuleId,
            UpdateTaxRuleRequest request,
            String clientIp
    ) {
        var tenant = organizationContextResolver.resolveAndAuthorize(
                organizationHeader, OrganizationPermission.BILLING_MANAGE);

        TaxRuleEntity entity = taxRuleRepository.findByIdAndOrganizationId(taxRuleId, tenant.organizationId())
                .orElseThrow(() -> new InvoicingException(
                        InvoicingErrorCode.TAX_RULE_NOT_FOUND,
                        "Tax rule not found."
                ));

        if (request.effectiveTo() != null && !request.effectiveTo().isAfter(entity.getEffectiveFrom())) {
            throw new InvoicingException(
                    InvoicingErrorCode.INVALID_TAX_CONFIGURATION,
                    "Tax rule effectiveTo must be strictly after effectiveFrom."
            );
        }

        Instant now = clockProvider.now();
        entity.update(
                request.name().trim(),
                request.description() != null ? request.description().trim() : null,
                request.ratePercent(),
                request.calculationMode() != null ? request.calculationMode() : entity.getCalculationMode(),
                request.appliesToCategory() != null ? request.appliesToCategory() : entity.getAppliesToCategory(),
                request.priorityOrder() != null ? request.priorityOrder() : entity.getPriorityOrder(),
                request.effectiveTo(),
                request.active() != null ? request.active() : entity.isActive(),
                now
        );
        taxRuleRepository.save(entity);

        auditRecorder.record(new AuditEventCommand(
                tenant.actorUserId(),
                tenant.actorRole(),
                tenant.organizationId(),
                "TAX_RULE_UPDATED",
                "TAX_RULE",
                entity.getId(),
                Map.of("code", entity.getCode(), "ratePercent", entity.getRatePercent().toPlainString()),
                clientIp
        ));
        eventPublisher.publishEvent(new TaxRuleChangedEvent(
                tenant.organizationId(), entity.getId(), entity.getCode(), entity.getEffectiveFrom()));
        return InvoicingMapper.toTaxRuleResponse(entity);
    }

    @Transactional(readOnly = true)
    public PagedResponse<TaxRuleResponse> listTaxRules(
            String organizationHeader,
            Boolean active,
            int page,
            int size
    ) {
        var tenant = organizationContextResolver.resolveAndAuthorize(
                organizationHeader, OrganizationPermission.ORG_READ);
        PageRequest pageable = PageRequest.of(Math.max(0, page), Math.min(Math.max(1, size), 100));
        Page<TaxRuleEntity> rows = active == null
                ? taxRuleRepository.findByOrganizationIdOrderByPriorityOrderAscCreatedAtDesc(tenant.organizationId(), pageable)
                : taxRuleRepository.findByOrganizationIdAndActiveOrderByPriorityOrderAscCreatedAtDesc(
                        tenant.organizationId(), active, pageable);
        return PagedResponse.from(rows.map(InvoicingMapper::toTaxRuleResponse));
    }

    @Transactional(readOnly = true)
    public TaxRuleResponse getTaxRule(String organizationHeader, UUID taxRuleId) {
        var tenant = organizationContextResolver.resolveAndAuthorize(
                organizationHeader, OrganizationPermission.ORG_READ);
        TaxRuleEntity entity = taxRuleRepository.findByIdAndOrganizationId(taxRuleId, tenant.organizationId())
                .orElseThrow(() -> new InvoicingException(
                        InvoicingErrorCode.TAX_RULE_NOT_FOUND,
                        "Tax rule not found."
                ));
        return InvoicingMapper.toTaxRuleResponse(entity);
    }
}
