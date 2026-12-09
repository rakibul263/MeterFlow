package com.meterflow.credits;

import com.meterflow.credits.api.CreditAccountAndApplicationController;
import com.meterflow.credits.api.CreditAccountResponse;
import com.meterflow.credits.api.CreditAccountStatus;
import com.meterflow.credits.api.CreditApplicationResponse;
import com.meterflow.credits.api.CreditApplicationStatus;
import com.meterflow.credits.api.CreditNoteController;
import com.meterflow.credits.api.CreditNoteResponse;
import com.meterflow.credits.api.CreditNoteSettlementType;
import com.meterflow.credits.api.CreditNoteStatus;
import com.meterflow.credits.api.CustomerCreditsSummaryResponse;
import com.meterflow.credits.api.DisputeAndCorrectionController;
import com.meterflow.credits.api.DisputeCategory;
import com.meterflow.credits.api.DisputeResponse;
import com.meterflow.credits.api.DisputeStatus;
import com.meterflow.credits.application.CreditAccountAndGrantService;
import com.meterflow.credits.application.CreditApplicationService;
import com.meterflow.credits.application.CreditExpirationService;
import com.meterflow.credits.application.CreditNoteService;
import com.meterflow.credits.application.CreditReversalAndRefundService;
import com.meterflow.credits.application.DisputeAndCorrectionService;
import com.meterflow.credits.application.LateEventAdjustmentService;
import com.meterflow.credits.domain.CreditsErrorCode;
import com.meterflow.credits.domain.CreditsException;
import com.meterflow.shared.api.AuthenticatedActor;
import com.meterflow.shared.api.CurrentActorAccessor;
import com.meterflow.shared.api.PlatformRole;
import com.meterflow.shared.config.MeterFlowObservabilityProperties;
import com.meterflow.shared.config.MeterFlowSecurityProperties;
import com.meterflow.shared.domain.CurrencyCode;
import com.meterflow.shared.exception.GlobalExceptionHandler;
import com.meterflow.shared.exception.ProblemDetailFactory;
import com.meterflow.shared.infrastructure.JdbcCommandIdempotencyService;
import com.meterflow.shared.logging.CorrelationIdFilter;
import com.meterflow.shared.security.AccessTokenAuthenticator;
import com.meterflow.shared.security.JwtAuthenticationFilter;
import com.meterflow.shared.security.RestAccessDeniedHandler;
import com.meterflow.shared.security.RestAuthenticationEntryPoint;
import com.meterflow.shared.security.SecurityConfig;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * WebMvc slice tests covering Phase 8 Credits, Credit Notes, Disputes, Corrections,
 * Reversals, and Late Adjustments endpoints: authentication, RBAC, validation, and RFC 9457 errors.
 */
@WebMvcTest(controllers = {
        CreditAccountAndApplicationController.class,
        CreditNoteController.class,
        DisputeAndCorrectionController.class
})
@ActiveProfiles("test")
@Import({
        GlobalExceptionHandler.class,
        ProblemDetailFactory.class,
        CorrelationIdFilter.class,
        JwtAuthenticationFilter.class,
        SecurityConfig.class,
        RestAuthenticationEntryPoint.class,
        RestAccessDeniedHandler.class,
        CurrentActorAccessor.class
})
@EnableConfigurationProperties({
        MeterFlowObservabilityProperties.class,
        MeterFlowSecurityProperties.class
})
class CreditsControllerSliceTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private CreditAccountAndGrantService accountAndGrantService;

    @MockitoBean
    private CreditApplicationService applicationService;

    @MockitoBean
    private CreditExpirationService expirationService;

    @MockitoBean
    private CreditNoteService creditNoteService;

    @MockitoBean
    private DisputeAndCorrectionService disputeAndCorrectionService;

    @MockitoBean
    private CreditReversalAndRefundService reversalAndRefundService;

    @MockitoBean
    private LateEventAdjustmentService lateEventAdjustmentService;

    @MockitoBean
    private AccessTokenAuthenticator tokenAuthenticator;

    @Test
    void rejectsUnauthenticatedRequestsAcrossAllCreditsEndpoints() throws Exception {
        UUID id = UUID.randomUUID();
        mockMvc.perform(get("/api/v1/customers/" + id + "/credits"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.errorCode").value("AUTHENTICATION_REQUIRED"));

        mockMvc.perform(post("/api/v1/invoices/" + id + "/credit-notes")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(post("/api/v1/correction-requests")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void enforcesValidationRbacAndDomainProblemDetailsOnCreditsApi() throws Exception {
        UUID orgId = UUID.randomUUID();
        UUID customerId = UUID.randomUUID();
        UUID invoiceId = UUID.randomUUID();
        UUID disputeId = UUID.randomUUID();
        UUID cnId = UUID.randomUUID();
        UUID appId = UUID.randomUUID();
        Instant now = Instant.parse("2026-05-01T12:00:00Z");

        AuthenticatedActor actor = new AuthenticatedActor(UUID.randomUUID(), "viewer@acme.io", PlatformRole.USER);
        when(tokenAuthenticator.authenticateBearerToken("tok-user")).thenReturn(Optional.of(actor));

        // Bean validation: negative credit grant amount & oversized page size rejected (400)
        mockMvc.perform(post("/api/v1/customers/" + customerId + "/credits/grants")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer tok-user")
                        .header("X-Organization-Id", orgId.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "currency": "BDT",
                                  "amount": -10.00,
                                  "category": "PROMOTIONAL",
                                  "reason": "Invalid negative"
                                }
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("VALIDATION_FAILED"));

        mockMvc.perform(get("/api/v1/credit-notes?size=101")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer tok-user")
                        .header("X-Organization-Id", orgId.toString()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("VALIDATION_FAILED"));

        // Customer reader (ORG_READ) succeeds reading credit balances & opening disputes
        when(accountAndGrantService.getCustomerCredits(any(), any()))
                .thenReturn(new CustomerCreditsSummaryResponse(orgId, customerId, List.of(
                        new CreditAccountResponse(UUID.randomUUID(), orgId, customerId, CurrencyCode.BDT,
                                CreditAccountStatus.ACTIVE, new BigDecimal("500.00"), new BigDecimal("500.00"),
                                BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO,
                                0L, now, now)
                )));
        mockMvc.perform(get("/api/v1/customers/" + customerId + "/credits")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer tok-user")
                        .header("X-Organization-Id", orgId.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accounts[0].availableBalanceAmount").value(500.00));

        when(disputeAndCorrectionService.openDispute(any(), any(), any(), any(), any()))
                .thenReturn(new DisputeResponse(
                        disputeId, orgId, customerId, invoiceId, null, DisputeCategory.INCORRECT_USAGE,
                        DisputeStatus.OPEN, "Count mismatch", null, "viewer@acme.io",
                        null, null, null, null, null, 0L, now, now
                ));
        mockMvc.perform(post("/api/v1/invoices/" + invoiceId + "/disputes")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer tok-user")
                        .header("X-Organization-Id", orgId.toString())
                        .header("Idempotency-Key", "disp-k1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "category": "INCORRECT_USAGE",
                                  "explanation": "Count mismatch"
                                }
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("OPEN"));

        // Non-billing reader denied granting credit or approving corrections (403 ACCESS_DENIED)
        doThrow(new AccessDeniedException("Requires BILLING_MANAGE"))
                .when(accountAndGrantService).grantOrFundCredit(any(), any(), any(), any(), any());
        mockMvc.perform(post("/api/v1/customers/" + customerId + "/credits/grants")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer tok-user")
                        .header("X-Organization-Id", orgId.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "currency": "BDT",
                                  "amount": 100.00,
                                  "category": "PROMOTIONAL",
                                  "reason": "Blocked for non-admin"
                                }
                                """))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("ACCESS_DENIED"));

        // Credit application success (201 Created) & RFC 9457 conflict mapping
        when(applicationService.applyCreditToInvoice(any(), any(), any(), any(), any()))
                .thenReturn(new CreditApplicationResponse(
                        appId, orgId, customerId, UUID.randomUUID(), invoiceId, CurrencyCode.BDT,
                        new BigDecimal("500.00"), BigDecimal.ZERO, CreditApplicationStatus.APPLIED,
                        UUID.randomUUID(), "Auto apply", "admin@acme.io", now, new BigDecimal("1000.00")
                ));
        mockMvc.perform(post("/api/v1/invoices/" + invoiceId + "/credits/apply")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer tok-user")
                        .header("X-Organization-Id", orgId.toString())
                        .header("Idempotency-Key", "app-k1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.remainingInvoiceOutstanding").value(1000.00));

        when(creditNoteService.finalizeCreditNote(any(), any(), any(), any()))
                .thenThrow(new CreditsException(CreditsErrorCode.CREDIT_NOTE_IMMUTABLE, "Finalized credit note is immutable."));
        mockMvc.perform(post("/api/v1/credit-notes/" + cnId + "/finalize")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer tok-user")
                        .header("X-Organization-Id", orgId.toString()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("CREDIT_NOTE_IMMUTABLE"));

        when(creditNoteService.getCreditNote(any(), any()))
                .thenReturn(new CreditNoteResponse(
                        cnId, "CN-2026-000001", orgId, customerId, invoiceId, null,
                        CurrencyCode.BDT, CreditNoteSettlementType.REDUCE_INVOICE_RECEIVABLE,
                        CreditNoteStatus.FINALIZED, new BigDecimal("400.00"), new BigDecimal("60.00"),
                        new BigDecimal("460.00"), "Correction", "admin@acme.io", "admin@acme.io",
                        now, now, null, UUID.randomUUID(), 1L, now, now, List.of()
                ));
        mockMvc.perform(get("/api/v1/credit-notes/" + cnId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer tok-user")
                        .header("X-Organization-Id", orgId.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.creditNoteNumber").value("CN-2026-000001"));

        doThrow(new JdbcCommandIdempotencyService.CommandIdempotencyConflictException("Key mismatch"))
                .when(disputeAndCorrectionService).createCorrectionRequest(any(), any(), any(), any());
        mockMvc.perform(post("/api/v1/correction-requests")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer tok-user")
                        .header("X-Organization-Id", orgId.toString())
                        .header("Idempotency-Key", "dup-key")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "invoiceId": "%s",
                                  "settlementType": "REDUCE_INVOICE_RECEIVABLE",
                                  "proposedSubtotalAmount": 100.00,
                                  "includeHistoricalTax": true,
                                  "reason": "Duplicate key conflict check"
                                }
                                """.formatted(invoiceId)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("IDEMPOTENCY_CONFLICT"));
    }
}
