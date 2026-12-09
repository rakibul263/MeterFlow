package com.meterflow.payments.application;

import com.meterflow.credits.api.CreditAppliedToInvoiceEvent;
import com.meterflow.credits.api.CreditNoteFinalizedEvent;
import com.meterflow.credits.api.CreditReversedEvent;
import com.meterflow.credits.api.CreditReversalTargetType;
import com.meterflow.invoicing.api.InvoiceFinalizedEvent;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;

/**
 * Spring Modulith domain listeners synchronizing invoice payable balances upon invoice finalization,
 * credit applications, credit note issuances, and reversals.
 */
@Component
public class PaymentsEventListeners {

    private final PaymentExecutionService paymentExecutionService;
    private final CustomerAccountStandingCoordinator standingCoordinator;

    public PaymentsEventListeners(
            PaymentExecutionService paymentExecutionService,
            CustomerAccountStandingCoordinator standingCoordinator
    ) {
        this.paymentExecutionService = paymentExecutionService;
        this.standingCoordinator = standingCoordinator;
    }

    @ApplicationModuleListener
    public void onInvoiceFinalized(InvoiceFinalizedEvent event) {
        paymentExecutionService.handleFinalizedInvoiceCollection(event);
    }

    @ApplicationModuleListener
    public void onCreditAppliedToInvoice(CreditAppliedToInvoiceEvent event) {
        standingCoordinator.syncInvoiceByCreditChange(
                event.organizationId(), event.invoiceId(), "Prepaid credit applied to invoice");
    }

    @ApplicationModuleListener
    public void onCreditNoteFinalized(CreditNoteFinalizedEvent event) {
        standingCoordinator.syncInvoiceByCreditChange(
                event.organizationId(), event.originalInvoiceId(),
                "Credit note " + event.creditNoteNumber() + " finalized");
    }

    @ApplicationModuleListener
    public void onCreditReversed(CreditReversedEvent event) {
        // Credit reversal may increase remaining payable on previously credited invoices
        if (event.targetType() == CreditReversalTargetType.CREDIT_APPLICATION) {
            // Synchronization occurs on next invoice payment summary read or manual payment attempt
        }
    }
}
