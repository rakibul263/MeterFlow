package com.meterflow.webhook.domain;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.List;

/**
 * Pure domain SPI resolving hostnames to IP addresses for registration-time and delivery-time SSRF validation.
 */
public interface WebhookDnsResolver {

    List<InetAddress> resolveAll(String host) throws UnknownHostException;
}
