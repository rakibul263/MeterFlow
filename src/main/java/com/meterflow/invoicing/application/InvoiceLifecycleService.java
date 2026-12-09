package com.meterflow.invoicing.application;

import com.meterflow.catalogue.api.PricingCalculationTraceResponse;
import com.meterflow.catalogue.api.PricingEngineApi;
import com.meterflow.customer.api.OrganizationPermission;
import com.meterflow.invoicing.api.FinalizeInvoiceRequest;
import com.meterflow.invoicing.api.InvoiceHistoryResponse;
import com.meterflow.invoicing.api.InvoiceLineResponse;
import com.meterflow.invoicing.api.InvoiceQueryApi;
import com.meterflow.invoicing.api.InvoiceResponse;
import com.meterflow.invoicing.api.InvoiceStatus;
import com.meterflow.invoicing.api.InvoiceTaxLineResponse;
import com.meterflow.invoicing.api.InvoiceTraceResponse;
import com.meterflow.invoicing.domain.InvoicingErrorCode;
import com.meterflow.invoicing.domain.InvoicingException;
import com.meterflow.invoicing.infrastructure.persistence.InvoiceEntity;
import com.meterflow.invoicing.infrastructure.persistence.InvoiceHistoryJpaRepository;
import com.meterflow.invoicing.infrastructure.persistence.InvoiceJpaRepository;
import com.meterflow.invoicing.infrastructure.persistence.InvoiceLineJpaRepository;
import com.meterflow.invoicing.infrastructure.persistence.InvoiceTaxLineJpaRepository;
import com.meterflow.shared.api.AuditEventCommand;
import com.meterflow.shared.api.AuditRecorder;
import com.meterflow.shared.api.CommandIdempotencyApi;
import com.meterflow.shared.api.PagedResponse;
import jakarta.persistence.criteria.Predicate;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Customer-safe invoice query, 1-call traceability, audit history, and idempotent finalization service.
 */
@Service
public class InvoiceLifecycleService implements InvoiceQueryApi {

    private final InvoiceJpaRepository invoiceRepository;
    private final InvoiceLineJpaRepository lineRepository;
    private final InvoiceTaxLineJpaRepository taxLineRepository;
    private final InvoiceHistoryJpaRepository historyRepository;
    private final PricingEngineApi pricingEngineApi;
    private final InvoiceFinalizer invoiceFinalizer;
    private final InvoicingOrganizationContextResolver organizationContextResolver;
    private final CommandIdempotencyApi commandIdempotencyApi;
    private final AuditRecorder auditRecorder;
    private final MeterFlowBillingProperties properties;

    public InvoiceLifecycleService(
            InvoiceJpaRepository invoiceRepository,
            InvoiceLineJpaRepository lineRepository,
            InvoiceTaxLineJpaRepository taxLineRepository,
            InvoiceHistoryJpaRepository historyRepository,
            PricingEngineApi pricingEngineApi,
            InvoiceFinalizer invoiceFinalizer,
            InvoicingOrganizationContextResolver organizationContextResolver,
            CommandIdempotencyApi commandIdempotencyApi,
            AuditRecorder auditRecorder,
            MeterFlowBillingProperties properties
    ) {
        this.invoiceRepository = invoiceRepository;
        this.lineRepository = lineRepository;
        this.taxLineRepository = taxLineRepository;
        this.historyRepository = historyRepository;
        this.pricingEngineApi = pricingEngineApi;
        this.invoiceFinalizer = invoiceFinalizer;
        this.organizationContextResolver = organizationContextResolver;
        this.commandIdempotencyApi = commandIdempotencyApi;
        this.auditRecorder = auditRecorder;
        this.properties = properties;
    }

    @Transactional(readOnly = true)
    public PagedResponse<InvoiceResponse> listInvoices(
            String organizationHeader,
            UUID customerId,
            UUID subscriptionId,
            InvoiceStatus status,
            UUID billingRunId,
            int page,
            int size
    ) {
        var tenant = organizationContextResolver.resolveAndAuthorize(
                organizationHeader, OrganizationPermission.ORG_READ);
        PageRequest pageable = PageRequest.of(
                Math.max(0, page),
                Math.min(Math.max(1, size), 100),
                Sort.by(Sort.Order.desc("createdAt"), Sort.Order.desc("id"))
        );

        Specification<InvoiceEntity> spec = (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            predicates.add(cb.equal(root.get("organizationId"), tenant.organizationId()));
            if (customerId != null) {
                predicates.add(cb.equal(root.get("customerId"), customerId));
            }
            if (subscriptionId != null) {
                predicates.add(cb.equal(root.get("subscriptionId"), subscriptionId));
            }
            if (status != null) {
                predicates.add(cb.equal(root.get("status"), status));
            }
            if (billingRunId != null) {
                predicates.add(cb.equal(root.get("billingRunId"), billingRunId));
            }
            return cb.and(predicates.toArray(new Predicate[0]));
        };

        Page<InvoiceEntity> rows = invoiceRepository.findAll(spec, pageable);
        return PagedResponse.from(rows.map(InvoicingMapper::toInvoiceResponse));
    }

    @Transactional(readOnly = true)
    public InvoiceResponse getInvoice(String organizationHeader, UUID invoiceId) {
        var tenant = organizationContextResolver.resolveAndAuthorize(
                organizationHeader, OrganizationPermission.ORG_READ);
        InvoiceEntity entity = invoiceRepository.findByIdAndOrganizationId(invoiceId, tenant.organizationId())
                .orElseThrow(() -> new InvoicingException(
                        InvoicingErrorCode.INVOICE_NOT_FOUND,
                        "Invoice not found."
                ));
        return InvoicingMapper.toInvoiceResponse(entity);
    }

    @Transactional(readOnly = true)
    public List<InvoiceLineResponse> listLines(String organizationHeader, UUID invoiceId) {
        var tenant = organizationContextResolver.resolveAndAuthorize(
                organizationHeader, OrganizationPermission.ORG_READ);
        requireInvoice(invoiceId, tenant.organizationId());
        return lineRepository.findByInvoiceIdOrderByLineNumberAsc(invoiceId).stream()
                .map(InvoicingMapper::toLineResponse)
                .toList();
    }

    @Transactional(readOnly = true)
    public PagedResponse<InvoiceHistoryResponse> getHistory(
            String organizationHeader,
            UUID invoiceId,
            int page,
            int size
    ) {
        var tenant = organizationContextResolver.resolveAndAuthorize(
                organizationHeader, OrganizationPermission.ORG_READ);
        requireInvoice(invoiceId, tenant.organizationId());
        PageRequest pageable = PageRequest.of(Math.max(0, page), Math.min(Math.max(1, size), 100));
        return PagedResponse.from(
                historyRepository.findByInvoiceIdAndOrganizationIdOrderByCreatedAtDescIdDesc(
                                invoiceId, tenant.organizationId(), pageable)
                        .map(InvoicingMapper::toHistoryResponse)
        );
    }

    @Transactional(readOnly = true)
    public InvoiceTraceResponse getInvoiceTrace(String organizationHeader, UUID invoiceId) {
        var tenant = organizationContextResolver.resolveAndAuthorize(
                organizationHeader, OrganizationPermission.ORG_READ);
        return findInvoiceTrace(tenant.organizationId(), invoiceId)
                .orElseThrow(() -> new InvoicingException(
                        InvoicingErrorCode.INVOICE_NOT_FOUND,
                        "Invoice not found."
                ));
    }

    @Transactional
    public InvoiceResponse finalizeInvoice(
            String organizationHeader,
            UUID invoiceId,
            String idempotencyKey,
            FinalizeInvoiceRequest request,
            String clientIp
    ) {
        var tenant = organizationContextResolver.resolveAndAuthorize(
                organizationHeader, OrganizationPermission.BILLING_MANAGE);

        return commandIdempotencyApi.execute(
                "INVOICE_FINALIZE:" + invoiceId,
                tenant.organizationId(),
                idempotencyKey,
                request != null ? request : Map.of(),
                200,
                InvoiceResponse.class,
                properties.idempotencyTtl(),
                () -> {
                    InvoiceEntity locked = invoiceRepository
                            .findByIdAndOrganizationIdForUpdate(invoiceId, tenant.organizationId())
                            .orElseThrow(() -> new InvoicingException(
                                    InvoicingErrorCode.INVOICE_NOT_FOUND,
                                    "Invoice not found."
                            ));

                    InvoiceResponse finalized = invoiceFinalizer.finalizeDraftInvoice(
                            locked,
                            tenant.actorUserId(),
                            tenant.actorEmail(),
                            request != null ? request.issueDate() : null,
                            request != null ? request.dueDays() : null,
                            request != null ? request.reason() : null
                    );

                    auditRecorder.record(new AuditEventCommand(
                            tenant.actorUserId(),
                            tenant.actorRole(),
                            tenant.organizationId(),
                            "INVOICE_FINALIZED",
                            "INVOICE",
                            finalized.id(),
                            Map.of(
                                    "invoiceNumber", finalized.invoiceNumber(),
                                    "grandTotalAmount", finalized.grandTotalAmount().toPlainString()
                            ),
                            clientIp
                    ));
                    return finalized;
                }
        ).response();
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<InvoiceResponse> findInvoice(UUID organizationId, UUID invoiceId) {
        return invoiceRepository.findByIdAndOrganizationId(invoiceId, organizationId)
                .map(InvoicingMapper::toInvoiceResponse);
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<InvoiceTraceResponse> findInvoiceTrace(UUID organizationId, UUID invoiceId) {
        Optional<InvoiceEntity> opt = invoiceRepository.findByIdAndOrganizationId(invoiceId, organizationId);
        if (opt.isEmpty()) {
            return Optional.empty();
        }
        InvoiceEntity inv = opt.get();
        List<InvoiceLineResponse> lines = lineRepository.findByInvoiceIdOrderByLineNumberAsc(inv.getId()).stream()
                .map(InvoicingMapper::toLineResponse)
                .toList();
        List<InvoiceTaxLineResponse> taxLines = taxLineRepository
                .findByInvoiceIdOrderByCreatedAtAscIdAsc(inv.getId()).stream()
                .map(InvoicingMapper::toTaxLineResponse)
                .toList();
        PricingCalculationTraceResponse pricingTrace = inv.getPricingCalculationId() != null
                ? pricingEngineApi.findCalculationTrace(organizationId, inv.getPricingCalculationId()).orElse(null)
                : null;
        return Optional.of(new InvoiceTraceResponse(
                InvoicingMapper.toInvoiceResponse(inv),
                lines,
                taxLines,
                pricingTrace,
                inv.getCalculationTrace()
        ));
    }

    @Override
    @Transactional(readOnly = true)
    public List<InvoiceResponse> findCustomerInvoices(UUID organizationId, UUID customerId) {
        return invoiceRepository.findByOrganizationIdAndCustomerIdOrderByCreatedAtDescIdDesc(organizationId, customerId)
                .stream()
                .map(InvoicingMapper::toInvoiceResponse)
                .toList();
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<InvoiceResponse> findFinalizedInvoiceForPeriod(UUID organizationId, UUID subscriptionPeriodId) {
        return invoiceRepository.findFirstByOrganizationIdAndSubscriptionPeriodIdAndStatus(
                        organizationId, subscriptionPeriodId, InvoiceStatus.FINALIZED)
                .map(InvoicingMapper::toInvoiceResponse);
    }

    @Override
    @Transactional(readOnly = true)
    public List<InvoiceResponse> findFinalizedInvoicesForCustomerInWindow(
            UUID organizationId,
            UUID customerId,
            Instant windowStart,
            Instant windowEnd
    ) {
        if (windowStart == null || windowEnd == null || !windowEnd.isAfter(windowStart)) {
            return List.of();
        }
        return invoiceRepository.findFinalizedForCustomerOverlappingWindow(
                        organizationId, customerId, windowStart, windowEnd)
                .stream()
                .map(InvoicingMapper::toInvoiceResponse)
                .toList();
    }

    private InvoiceEntity requireInvoice(UUID invoiceId, UUID organizationId) {
        return invoiceRepository.findByIdAndOrganizationId(invoiceId, organizationId)
                .orElseThrow(() -> new InvoicingException(
                        InvoicingErrorCode.INVOICE_NOT_FOUND,
                        "Invoice not found."
                ));
    }
}
