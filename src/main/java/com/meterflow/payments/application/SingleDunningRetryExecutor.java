package com.meterflow.payments.application;

import com.meterflow.payments.api.PaymentProvider;
import com.meterflow.payments.api.PaymentProviderOutcome;
import com.meterflow.payments.api.ProviderChargeResult;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.Map;
import java.util.UUID;

/**
 * Isolated per-retry executor pairing {@code FOR UPDATE SKIP LOCKED} claim (TX1),
 * non-transactional {@link PaymentProvider} charge execution, and atomic state/account/subscription
 * transition persistence (TX2).
 */
@Service
public class SingleDunningRetryExecutor {

    private static final Logger log = LoggerFactory.getLogger(SingleDunningRetryExecutor.class);

    private final PaymentTransactionHelper txHelper;
    private final PaymentProvider paymentProvider;

    public SingleDunningRetryExecutor(
            PaymentTransactionHelper txHelper,
            PaymentProvider paymentProvider
    ) {
        this.txHelper = txHelper;
        this.paymentProvider = paymentProvider;
    }

    public ExecutionOutcome processSingleDueRetry(UUID retryId, UUID actorUserId, String actorIdentity) {
        var claim = txHelper.claimDunningRetryForExecution(retryId, actorUserId, actorIdentity);
        if (!claim.claimed()) {
            return claim.alreadySettled() ? ExecutionOutcome.SETTLED_BEFORE_CHARGE : ExecutionOutcome.SKIPPED;
        }

        ProviderChargeResult providerResult;
        try {
            providerResult = paymentProvider.charge(claim.command());
        } catch (RuntimeException ex) {
            log.warn("Provider threw exception during Day {} dunning retry {}: {}",
                    claim.retryDayOffset(), retryId, ex.getMessage());
            providerResult = new ProviderChargeResult(
                    PaymentProviderOutcome.TEMPORARY_ERROR,
                    null,
                    "PROVIDER_EXCEPTION",
                    ex.getMessage() != null ? ex.getMessage() : "Provider invocation error",
                    Map.of("exception", ex.getClass().getSimpleName()),
                    0L
            );
        }

        try {
            var result = txHelper.completeClaimedDunningRetry(claim, providerResult, actorUserId, actorIdentity);
            return switch (result) {
                case RECOVERED -> ExecutionOutcome.RECOVERED;
                case FAILED_CONTINUE -> ExecutionOutcome.FAILED_RETRY;
                case SUSPENDED -> ExecutionOutcome.SUSPENDED;
            };
        } catch (RuntimeException ex) {
            log.error("Failed persisting dunning retry {} outcome; flagging payment REQUIRES_REVIEW", retryId, ex);
            txHelper.markUnexpectedExceptionRequiresReview(
                    claim.command().organizationId(),
                    claim.command().paymentId(),
                    claim.command().attemptId(),
                    ex.getMessage()
            );
            throw ex;
        }
    }

    public enum ExecutionOutcome {
        RECOVERED,
        FAILED_RETRY,
        SUSPENDED,
        SETTLED_BEFORE_CHARGE,
        SKIPPED
    }
}
