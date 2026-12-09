# MeterFlow — Mock Payment Provider Design

## 1. Provider Abstraction (`PaymentProvider` SPI)

Application services in [PaymentExecutionService.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/payments/application/PaymentExecutionService.java) and [SingleDunningRetryExecutor.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/payments/application/SingleDunningRetryExecutor.java) depend strictly on the exported [PaymentProvider.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/payments/api/PaymentProvider.java) interface (`providerName()`, `charge(ProviderChargeCommand)`). Future real gateways (e.g., Stripe, SSLCOMMERZ) implement this interface without rewriting payment or dunning workflows.

## 2. Deterministic Local Provider (`MockPaymentProvider`)

Implemented in [MockPaymentProvider.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/payments/infrastructure/MockPaymentProvider.java) and [MockPaymentScenarioRegistry.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/payments/infrastructure/MockPaymentScenarioRegistry.java):

- **Zero randomness**: Deterministic responses derived from `MockPaymentScenarioRegistry` precedence (`(invoiceId, attemptNumber)` > `customerId` > `paymentMethodToken` > `attemptNumber`), fixture tokens (`tok_declined`, `tok_insufficient_funds`, `tok_temp_error`, `tok_timeout`), or `meterflow.payments.mock.default-outcome`.
- **Supported outcomes (`PaymentProviderOutcome`)**: `SUCCEEDED`, `DECLINED` (`CARD_DECLINED`), `INSUFFICIENT_FUNDS` (`INSUFFICIENT_FUNDS`), `TEMPORARY_ERROR` (`PROVIDER_TEMPORARY_UNAVAILABLE`), `TIMEOUT` (`GATEWAY_TIMEOUT`).
- **Provider idempotency cache**: Calls carrying the same `providerIdempotencyKey` replay the exact initial `ProviderChargeResult` deterministically without re-evaluating side effects.
- **Metadata sanitization**: Only masked token summaries and safe gateway diagnostics pass through `TokenSanitizer.sanitizeMetadata(...)`.

## 3. Anti-Bypass Customer Controls

- [InitiatePaymentRequest.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/payments/api/InitiatePaymentRequest.java) omits any outcome override flag (`amount`, `currency`, `paymentMethodToken`, `reason` only).
- Simulation rule management ([PlatformMockPaymentController.java](file:///Users/shuvo/Programming/Projects/MeterFlow/src/main/java/com/meterflow/payments/api/PlatformMockPaymentController.java)) is annotated `@PreAuthorize("hasRole('PLATFORM_ADMIN')")` and disabled in default production config (`meterflow.payments.mock.simulation-endpoint-enabled: false`). Ordinary organization members and customers receive `403 ACCESS_DENIED`.
