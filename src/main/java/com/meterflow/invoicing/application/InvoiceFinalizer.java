package com.meterflow.invoicing.application;

import com.meterflow.invoicing.api.InvoiceFinalizedEvent;
import com.meterflow.invoicing.api.InvoiceHistoryEventType;
import com.meterflow.invoicing.api.InvoiceResponse;
import com.meterflow.invoicing.api.InvoiceStatus;
import com.meterflow.invoicing.domain.InvoiceNumber;
import com.meterflow.invoicing.domain.InvoiceStateMachine;
import com.meterflow.invoicing.domain.InvoiceTotals;
import com.meterflow.invoicing.domain.InvoicingErrorCode;
import com.meterflow.invoicing.domain.InvoicingException;
import com.meterflow.invoicing.infrastructure.persistence.InvoiceEntity;
import com.meterflow.invoicing.infrastructure.persistence.InvoiceJpaRepository;
import com.meterflow.invoicing.infrastructure.persistence.InvoiceLineEntity;
import com.meterflow.invoicing.infrastructure.persistence.InvoiceLineJpaRepository;
import com.meterflow.invoicing.infrastructure.persistence.InvoiceTaxLineEntity;
import com.meterflow.invoicing.infrastructure.persistence.InvoiceTaxLineJpaRepository;
import com.meterflow.invoicing.infrastructure.persistence.JdbcInvoiceNumberAllocator;
import com.meterflow.shared.api.ClockProvider;
import com.meterflow.shared.api.OutboxCommand;
import com.meterflow.shared.api.OutboxWriter;
import com.meterflow.shared.domain.Money;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Atomically validates, numbers, freezes, and publishes finalized invoices
 * using {@link JdbcInvoiceNumberAllocator}, Spring Modulith domain events, and {@link OutboxWriter}.
 */
@Service
public class InvoiceFinalizer {

    private final InvoiceJpaRepository invoiceRepository;
    private final InvoiceLineJpaRepository lineRepository;
    private final InvoiceTaxLineJpaRepository taxLineRepository;
    private final InvoiceStateMachine stateMachine;
    private final JdbcInvoiceNumberAllocator numberAllocator;
    private final InvoiceHistoryRecorder historyRecorder;
    private final ApplicationEventPublisher eventPublisher;
    private final OutboxWriter outboxWriter;
    private final ClockProvider clockProvider;
    private final BillingMetrics metrics;
    private final MeterFlowBillingProperties properties;

    public InvoiceFinalizer(
            InvoiceJpaRepository invoiceRepository,
            InvoiceLineJpaRepository lineRepository,
            InvoiceTaxLineJpaRepository taxLineRepository,
            InvoiceStateMachine stateMachine,
            JdbcInvoiceNumberAllocator numberAllocator,
            InvoiceHistoryRecorder historyRecorder,
            ApplicationEventPublisher eventPublisher,
            OutboxWriter outboxWriter,
            ClockProvider clockProvider,
            BillingMetrics metrics,
            MeterFlowBillingProperties properties
    ) {
        this.invoiceRepository = invoiceRepository;
        this.lineRepository = lineRepository;
        this.taxLineRepository = taxLineRepository;
        this.stateMachine = stateMachine;
        this.numberAllocator = numberAllocator;
        this.historyRecorder = historyRecorder;
        this.eventPublisher = eventPublisher;
        this.outboxWriter = outboxWriter;
        this.clockProvider = clockProvider;
        this.metrics = metrics;
        this.properties = properties;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public InvoiceResponse finalizeDraftInvoice(
            InvoiceEntity lockedInvoice,
            UUID actorUserId,
            String actorIdentity,
            Instant requestedIssueDate,
            Integer requestedDueDays,
            String reason
    ) {
        InvoiceStatus currentStatus = lockedInvoice.getStatus();
        try {
            stateMachine.assertFinalizable(currentStatus);
            validatePersistedFinancialConsistency(lockedInvoice);
        } catch (RuntimeException ex) {
            metrics.recordFinalizationFailed();
            if (ex instanceof InvoicingException) {
                historyRecorder.recordFailedOperationRequiresNew(
                        lockedInvoice.getOrganizationId(),
                        lockedInvoice.getId(),
                        currentStatus,
                        actorUserId,
                        actorIdentity,
                        "FINALIZE",
                        ex.getMessage()
                );
            }
            throw ex;
        }

        Instant now = clockProvider.now();
        Instant issueDate = requestedIssueDate != null ? requestedIssueDate : now;
        int dueDays = requestedDueDays != null ? requestedDueDays : properties.defaultDueDays();
        Instant dueDate = issueDate.plus(dueDays, ChronoUnit.DAYS);

        String assignedNumber = lockedInvoice.getInvoiceNumber();
        if (assignedNumber == null || assignedNumber.isBlank()) {
            InvoiceNumber number = numberAllocator.allocateNext(
                    lockedInvoice.getOrganizationId(), properties.invoiceNumberPrefix(), issueDate);
            assignedNumber = number.value();
        }

        lockedInvoice.finalizeInvoice(assignedNumber, issueDate, dueDate, now);
        invoiceRepository.saveAndFlush(lockedInvoice);

        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("invoiceNumber", assignedNumber);
        meta.put("grandTotalAmount", lockedInvoice.getGrandTotalAmount());
        meta.put("currency", lockedInvoice.getCurrency().name());
        historyRecorder.record(
                lockedInvoice.getOrganizationId(),
                lockedInvoice.getId(),
                InvoiceHistoryEventType.FINALIZED,
                currentStatus,
                InvoiceStatus.FINALIZED,
                actorUserId,
                actorIdentity,
                reason != null ? reason : "Invoice finalized",
                meta
        );

        InvoiceFinalizedEvent event = new InvoiceFinalizedEvent(
                lockedInvoice.getId(),
                assignedNumber,
                lockedInvoice.getOrganizationId(),
                lockedInvoice.getCustomerId(),
                lockedInvoice.getSubscriptionId(),
                lockedInvoice.getSubscriptionPeriodId(),
                lockedInvoice.getCurrency(),
                lockedInvoice.getSubtotalAmount(),
                lockedInvoice.getTaxTotalAmount(),
                lockedInvoice.getGrandTotalAmount(),
                issueDate,
                dueDate,
                now
        );
        eventPublisher.publishEvent(event);

        Map<String, Object> outboxPayload = new LinkedHashMap<>();
        outboxPayload.put("invoiceId", lockedInvoice.getId().toString());
        outboxPayload.put("invoiceNumber", assignedNumber);
        outboxPayload.put("organizationId", lockedInvoice.getOrganizationId().toString());
        outboxPayload.put("customerId", lockedInvoice.getCustomerId().toString());
        outboxPayload.put("subscriptionId", lockedInvoice.getSubscriptionId().toString());
        outboxPayload.put("currency", lockedInvoice.getCurrency().name());
        outboxPayload.put("subtotalAmount", lockedInvoice.getSubtotalAmount());
        outboxPayload.put("taxTotalAmount", lockedInvoice.getTaxTotalAmount());
        outboxPayload.put("grandTotalAmount", lockedInvoice.getGrandTotalAmount());
        outboxPayload.put("finalizedAt", now.toString());
        outboxWriter.enqueue(new OutboxCommand("INVOICE", lockedInvoice.getId(), "invoice.finalized", outboxPayload));

        metrics.recordInvoiceFinalized();
        return InvoicingMapper.toInvoiceResponse(lockedInvoice);
    }

    private void validatePersistedFinancialConsistency(InvoiceEntity invoice) {
        List<InvoiceLineEntity> lines = lineRepository.findByInvoiceIdOrderByLineNumberAsc(invoice.getId());
        List<InvoiceTaxLineEntity> taxLines = taxLineRepository.findByInvoiceIdOrderByCreatedAtAscIdAsc(invoice.getId());

        Money lineSum = Money.zero(invoice.getCurrency());
        for (InvoiceLineEntity line : lines) {
            if (line.getCurrency() != invoice.getCurrency()) {
                throw new InvoicingException(
                        InvoicingErrorCode.INVOICE_INVARIANT_VIOLATION,
                        "Invoice line currency mismatches invoice header."
                );
            }
            lineSum = lineSum.add(Money.of(line.getNetAmount(), invoice.getCurrency()));
        }
        Money taxSum = Money.zero(invoice.getCurrency());
        for (InvoiceTaxLineEntity taxLine : taxLines) {
            if (taxLine.getCurrency() != invoice.getCurrency()) {
                throw new InvoicingException(
                        InvoicingErrorCode.INVOICE_INVARIANT_VIOLATION,
                        "Invoice tax line currency mismatches invoice header."
                );
            }
            taxSum = taxSum.add(Money.of(taxLine.getTaxAmount(), invoice.getCurrency()));
        }

        Money subtotal = Money.of(invoice.getSubtotalAmount(), invoice.getCurrency());
        Money discount = Money.of(invoice.getDiscountTotalAmount(), invoice.getCurrency());
        Money taxTotal = Money.of(invoice.getTaxTotalAmount(), invoice.getCurrency());
        Money grandTotal = Money.of(invoice.getGrandTotalAmount(), invoice.getCurrency());

        if (lineSum.compareTo(subtotal) != 0) {
            throw new InvoicingException(
                    InvoicingErrorCode.INVOICE_INVARIANT_VIOLATION,
                    "Invoice subtotal does not reconcile with persisted lines before finalization."
            );
        }
        if (taxSum.compareTo(taxTotal) != 0) {
            throw new InvoicingException(
                    InvoicingErrorCode.INVOICE_INVARIANT_VIOLATION,
                    "Invoice tax total does not reconcile with persisted tax lines before finalization."
            );
        }
        new InvoiceTotals(subtotal, discount, taxTotal, grandTotal);
    }
}
