package com.meterflow.credits.application;

import com.meterflow.credits.api.CreditExpirationBatchResult;
import com.meterflow.credits.infrastructure.persistence.CreditGrantJpaRepository;
import com.meterflow.customer.api.OrganizationPermission;
import com.meterflow.shared.api.ClockProvider;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Bounded batch credit expiration processor with manual operator trigger and scheduled polling support.
 */
@Service
public class CreditExpirationService {

    private static final Logger log = LoggerFactory.getLogger(CreditExpirationService.class);

    private final CreditGrantJpaRepository grantRepository;
    private final SingleGrantExpirationExecutor singleExecutor;
    private final CreditsOrganizationContextResolver contextResolver;
    private final MeterFlowCreditsProperties properties;
    private final ClockProvider clockProvider;

    public CreditExpirationService(
            CreditGrantJpaRepository grantRepository,
            SingleGrantExpirationExecutor singleExecutor,
            CreditsOrganizationContextResolver contextResolver,
            MeterFlowCreditsProperties properties,
            ClockProvider clockProvider
    ) {
        this.grantRepository = grantRepository;
        this.singleExecutor = singleExecutor;
        this.contextResolver = contextResolver;
        this.properties = properties;
        this.clockProvider = clockProvider;
    }

    public CreditExpirationBatchResult triggerManualExpirationPass(String organizationHeader) {
        contextResolver.resolveAndAuthorize(organizationHeader, OrganizationPermission.BILLING_MANAGE);
        return processDueExpirations();
    }

    public CreditExpirationBatchResult processDueExpirations() {
        Instant now = clockProvider.now();
        List<UUID> dueGrantIds = grantRepository.findDueExpirableGrantIds(now, properties.expirationBatchSize());
        int expired = 0;
        int skipped = 0;

        for (UUID grantId : dueGrantIds) {
            try {
                if (singleExecutor.expireSingleGrantRequiresNew(grantId)) {
                    expired++;
                } else {
                    skipped++;
                }
            } catch (Exception ex) {
                skipped++;
                log.warn("Credit expiration skipped/failed for grantId={}: {}", grantId, ex.getMessage());
            }
        }
        return new CreditExpirationBatchResult(now, expired, skipped);
    }
}
