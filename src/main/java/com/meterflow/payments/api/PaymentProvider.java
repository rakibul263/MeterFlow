package com.meterflow.payments.api;

/**
 * Provider-agnostic payment gateway contract implemented locally by {@code MockPaymentProvider}
 * so future gateways can plug in without modifying payment or dunning workflows.
 */
public interface PaymentProvider {

    String providerName();

    ProviderChargeResult charge(ProviderChargeCommand command);
}
