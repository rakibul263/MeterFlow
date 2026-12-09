package com.meterflow.webhook.infrastructure;

import com.meterflow.webhook.domain.WebhookDnsResolver;
import org.springframework.stereotype.Component;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.Arrays;
import java.util.List;

@Component
public class JdkWebhookDnsResolver implements WebhookDnsResolver {

    @Override
    public List<InetAddress> resolveAll(String host) throws UnknownHostException {
        return Arrays.asList(InetAddress.getAllByName(host));
    }
}
